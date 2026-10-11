package cn.campus;

import cn.campus.academic.CampusStore;
import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.*;

/** Opt-in real HTTP benchmark. Never targets the application database or existing accounts. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@EnabledIfSystemProperty(named="campus.loadTest",matches="true")
class PeakLoadIT {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired CampusStore db;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder passwords;
    @Autowired cn.campus.academic.ReadModelVersion readVersion;
    static final String PASSWORD="PeakFixture2026!";
    final List<Map<String,Object>> reports=new ArrayList<>();
    final List<Client> clients=new ArrayList<>();
    HttpClient http;
    static class Client { String username,cookie="",csrf; Set<String> grades=new HashSet<>(); }
    record Measurement(long elapsedMs,int attempts,int busy,int limited,int status,String error) {}
    final AtomicInteger completed=new AtomicInteger();
    final AtomicInteger networkErrors=new AtomicInteger();
    @Autowired org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext serverContext;
    @Test void transportProbe()throws Exception {
        var connector=((org.springframework.boot.web.embedded.tomcat.TomcatWebServer)serverContext.getWebServer()).getTomcat().getConnector();
        var protocol=(org.apache.coyote.AbstractProtocol<?>)connector.getProtocolHandler();
        System.out.println("TRANSPORT maxConnections="+protocol.getMaxConnections()+", acceptCount="+protocol.getAcceptCount()+", timeout="+protocol.getConnectionTimeout()+", keepAlive="+protocol.getKeepAliveTimeout());
        try(var pool=Executors.newVirtualThreadPerTaskExecutor();var client=HttpClient.newBuilder().executor(pool).connectTimeout(Duration.ofSeconds(10)).version(HttpClient.Version.HTTP_1_1).build()){
            List<Future<Integer>> futures=new ArrayList<>();var start=new CountDownLatch(1);
            for(int i=0;i<1000;i++)futures.add(pool.submit(()->{start.await();try{
                if(Boolean.getBoolean("campus.socketProbe")){
                    try(var socket=new java.net.Socket()){
                        socket.connect(new java.net.InetSocketAddress("127.0.0.1",port),10000);socket.setSoTimeout(30000);
                        socket.getOutputStream().write(("GET /api/auth/csrf HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                        var reader=new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream()));String line=reader.readLine();int status=Integer.parseInt(line.split(" ")[1]);while(reader.readLine()!=null){}return status;
                    }
                }
                return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/auth/csrf")).timeout(Duration.ofSeconds(30)).GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode();
            }catch(Exception ex){if(networkErrors.incrementAndGet()<=2)ex.printStackTrace();return -1;}}));
            start.countDown();Map<Integer,Integer> codes=new TreeMap<>();for(var f:futures)codes.merge(f.get(45,TimeUnit.SECONDS),1,Integer::sum);
            System.out.println("TRANSPORT results="+codes);assertThat(codes.keySet()).isSubsetOf(200,503);
        }
    }
    @Test void loginThenGradesAndMixedPeak()throws Exception {
        int population=Integer.getInteger("campus.loadUsers",1000);
        assertThat(population).isBetween(10,1000);
        try(var executor=Executors.newVirtualThreadPerTaskExecutor();
            var transport=HttpClient.newBuilder().executor(executor).connectTimeout(Duration.ofSeconds(10)).version(HttpClient.Version.HTTP_1_1).build()) {
            http=transport;
            seed(population);
            // Establish CSRF sessions before the timed authentication burst; no fabricated authentication.
            run("csrf-setup",population,executor,i->request(clients.get(i),"GET","/api/auth/csrf",null,false),32);
            run("login-peak",population,executor,i->request(clients.get(i),"POST","/api/auth/login",Map.of("username",clients.get(i).username,"password",PASSWORD),false),population);
            int first=Math.min(500,population);
            run("grades-first-500",first,executor,i->request(clients.get(i),"GET","/api/student/grades?pageSize=100",null,true),first);
            run("grades-warm-500",first,executor,i->request(clients.get(i),"GET","/api/student/grades?pageSize=100",null,true),first);
            readVersion.changed();
            run("grades-cold-population",population,executor,i->request(clients.get(i),"GET","/api/student/grades?pageSize=100",null,true),population);
            run("grades-warm-population",population,executor,i->request(clients.get(i),"GET","/api/student/grades?pageSize=100",null,true),population);
            sustained(population,executor);
            // Use disjoint users for simultaneous login and grade requests to avoid intentional session-ID rotation races.
            int loginUsers=Math.max(10,population/10);
            run("csrf-refresh",loginUsers,executor,i->request(clients.get(i),"GET","/api/auth/csrf",null,false),32);
            run("mixed-login-and-grades",population,executor,i->i<loginUsers
                ?request(clients.get(i),"POST","/api/auth/login",Map.of("username",clients.get(i).username,"password",PASSWORD),false)
                :request(clients.get(i),"GET","/api/student/grades?pageSize=100",null,true),population);
            writeReport(population);
            assertThat(reports.stream().mapToInt(r->((Number)r.get("failures")).intValue()).sum()).isZero();
        }
    }
    void seed(int users) {
        TestData.reset(jdbc);
        long major=db.insert("INSERT INTO major(code,name) VALUES('LOAD','压力测试专业')");
        long cls=db.insert("INSERT INTO school_class(code,name,major_id,entry_year) VALUES('LOAD','压力测试班级',?,2026)",major);
        String hash=passwords.encode(PASSWORD);
        long teacherUser=db.insert("INSERT INTO sys_user(username,password_hash,role,must_change_password) VALUES('load-teacher',?,'TEACHER',FALSE)",hash);
        long teacher=db.insert("INSERT INTO teacher(user_id,teacher_no,name) VALUES(?,'LOAD','压力测试教师')",teacherUser);
        long term=db.insert("INSERT INTO term(code,name,start_date,week_count,selection_start,selection_end,drop_end,grading_start,status) VALUES('LOAD','压力测试学期','2026-01-01',16,'2026-01-01','2026-01-02','2026-01-03','2026-01-04','ACTIVE')");
        List<Object[]> accounts=new ArrayList<>();
        for(int i=0;i<users;i++){var client=new Client();client.username=String.format(Locale.ROOT,"load-student-%04d",i);clients.add(client);accounts.add(new Object[]{client.username,hash});}
        jdbc.batchUpdate("INSERT INTO sys_user(username,password_hash,role,must_change_password) VALUES(?,?,'STUDENT',FALSE)",accounts);
        jdbc.update("INSERT INTO student(user_id,student_no,name,class_id) SELECT id,username,username,? FROM sys_user WHERE role='STUDENT'",cls);
        for(int i=0;i<21;i++){
            long course=db.insert("INSERT INTO course(code,name,credits,category) VALUES(?,?,1,'ELECTIVE')","LOAD"+i,"压力测试课程"+i);
            long offering=db.insert("INSERT INTO course_offering(code,course_id,term_id,teacher_id,capacity,credit_snapshot,category_snapshot,status) VALUES(?,?,?,?,?,1,'ELECTIVE','PUBLISHED')","LOAD"+i,course,term,teacher,users);
            jdbc.update("INSERT INTO enrollment(student_id,offering_id) SELECT id,? FROM student",offering);
            jdbc.update("INSERT INTO grade(enrollment_id,score,published_at,updated_by) SELECT e.id,40+MOD(e.student_id,60),"+(i<20?"UTC_TIMESTAMP(3)":"NULL")+",? FROM enrollment e WHERE e.offering_id=?",teacherUser,offering);
        }
        Map<String,Client> byName=new HashMap<>();clients.forEach(c->byName.put(c.username,c));
        jdbc.query("SELECT u.username,g.id FROM grade g JOIN enrollment e ON e.id=g.enrollment_id JOIN student s ON s.id=e.student_id JOIN sys_user u ON u.id=s.user_id WHERE g.published_at IS NOT NULL",rs->{byName.get(rs.getString(1)).grades.add(rs.getString(2));});
        assertThat(clients).allSatisfy(c->assertThat(c.grades).hasSize(20));
        System.out.println("PEAK fixture ready: users="+users+", publishedGrades="+(20*users)+", drafts="+users);
    }
    Measurement request(Client c,String method,String path,Object body,boolean grades) {
        long start=System.nanoTime();int attempts=0,busy=0,limited=0,status=0;
        long deadline=start+TimeUnit.MINUTES.toNanos(6);
        try {
            while(true){
                attempts++;
                var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(30));
                if(!c.cookie.isEmpty())builder.header("Cookie",c.cookie);
                if(body!=null)builder.header("X-CSRF-TOKEN",c.csrf).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
                else builder.GET();
                var response=http.send(builder.build(),HttpResponse.BodyHandlers.ofString());status=response.statusCode();
                for(String cookie:response.headers().allValues("set-cookie"))if(cookie.startsWith("JSESSIONID="))c.cookie=cookie.split(";",2)[0];
                if(status==503 && System.nanoTime()<deadline){
                    busy++;
                    int minimum=Integer.parseInt(response.headers().firstValue("retry-after").orElse("3"));
                    // Simulate patient clients with exponential backoff and jitter; never auto-replay business writes.
                    int spread=Math.min(20,Math.max(2,attempts*2));
                    Thread.sleep(minimum*1000L+ThreadLocalRandom.current().nextLong(250,spread*1000L));continue;
                }
                if(status==429)limited++;
                if(status!=200)return new Measurement(ms(start),attempts,busy,limited,status,"HTTP_"+status);
                JsonNode data=json.readTree(response.body()).get("data");
                if(path.equals("/api/auth/csrf"))c.csrf=data.get("token").asText();
                if(grades){
                    Set<String> returned=new HashSet<>();data.get("items").forEach(row->returned.add(row.get("id").asText()));
                    if(data.get("total").asInt()!=20 || !returned.equals(c.grades))return new Measurement(ms(start),attempts,busy,limited,status,"GRADE_OWNERSHIP_OR_DRAFT_ERROR");
                }
                return new Measurement(ms(start),attempts,busy,limited,status,"");
            }
        }catch(Exception ex){if(networkErrors.incrementAndGet()<=2){System.out.println("PEAK network failure after "+ms(start)+"ms attempts="+attempts);ex.printStackTrace();}Throwable cause=ex;while(cause.getCause()!=null)cause=cause.getCause();return new Measurement(ms(start),attempts,busy,limited,status,ex.getClass().getSimpleName()+":"+cause.getClass().getSimpleName());}
    }
    void run(String name,int count,ExecutorService pool,IntFunction<Measurement> action,int concurrent)throws Exception {
        var start=new CountDownLatch(1);var permits=new Semaphore(concurrent);List<Future<Measurement>> futures=new ArrayList<>();
        int rampMs=concurrent>=100?Integer.getInteger("campus.loadRampMs",1000):0;
        completed.set(0);long begin=System.nanoTime();
        System.out.println("PEAK start "+name+" users="+count);
        for(int i=0;i<count;i++){int index=i;futures.add(pool.submit(()->{
            start.await();if(rampMs>0)Thread.sleep((long)index*rampMs/count);permits.acquire();try{return action.apply(index);}finally{permits.release();int n=completed.incrementAndGet();if(n%100==0)System.out.println("PEAK progress "+name+" "+n+"/"+count);}
        }));}
        start.countDown();List<Measurement> measurements=new ArrayList<>();
        for(var future:futures)measurements.add(future.get(7,TimeUnit.MINUTES));
        long elapsed=ms(begin);var sorted=measurements.stream().mapToLong(Measurement::elapsedMs).sorted().toArray();
        var report=new LinkedHashMap<String,Object>();report.put("scenario",name);report.put("users",count);report.put("elapsedMs",elapsed);
        report.put("arrivalSpreadMs",rampMs);
        report.put("completedPerSecond",Math.round(measurements.stream().filter(m->m.error().isEmpty()).count()*100000.0/Math.max(1,elapsed))/100.0);
        report.put("p50Ms",percentile(sorted,0.5));report.put("p95Ms",percentile(sorted,0.95));report.put("p99Ms",percentile(sorted,0.99));
        report.put("attempts",measurements.stream().mapToInt(Measurement::attempts).sum());
        report.put("busy503",measurements.stream().mapToInt(Measurement::busy).sum());report.put("limited429",measurements.stream().mapToInt(Measurement::limited).sum());
        report.put("firstAttemptSuccess",measurements.stream().filter(m->m.attempts()==1&&m.error().isEmpty()).count());
        report.put("failures",measurements.stream().filter(m->!m.error().isEmpty()).count());
        report.put("errors",measurements.stream().filter(m->!m.error().isEmpty()).map(Measurement::error).distinct().toList());
        if(name.equals("mixed-login-and-grades")){
            int loginUsers=Math.max(10,count/10);
            long[] gradeTimes=measurements.subList(loginUsers,count).stream().mapToLong(Measurement::elapsedMs).sorted().toArray();
            if(gradeTimes.length>0){report.put("gradeRequests",gradeTimes.length);report.put("gradeP95Ms",percentile(gradeTimes,0.95));report.put("gradeBusy503",measurements.subList(loginUsers,count).stream().mapToInt(Measurement::busy).sum());}
        }
        reports.add(report);System.out.println("PEAK result "+json.writeValueAsString(report));
        writeReport(clients.size());
        assertThat(report.get("failures")).as(name).isEqualTo(0L);
    }
    void sustained(int population,ExecutorService pool)throws Exception {
        long begin=System.nanoTime(),deadline=begin+TimeUnit.SECONDS.toNanos(30);
        Queue<Measurement> results=new ConcurrentLinkedQueue<>();List<Future<?>> futures=new ArrayList<>();
        System.out.println("PEAK start grades-sustained-30s users="+population);
        int rampMs=Integer.getInteger("campus.loadRampMs",1000);AtomicInteger index=new AtomicInteger();
        for(var client:clients){int offset=index.getAndIncrement();futures.add(pool.submit(()->{
            try{if(rampMs>0)Thread.sleep((long)offset*rampMs/population);}catch(InterruptedException ex){Thread.currentThread().interrupt();return;}
            while(System.nanoTime()<deadline){
                results.add(request(client,"GET","/api/student/grades?pageSize=100",null,true));
                try{Thread.sleep(ThreadLocalRandom.current().nextLong(700,1300));}catch(InterruptedException ex){Thread.currentThread().interrupt();return;}
            }
        }));}
        for(var future:futures)future.get(2,TimeUnit.MINUTES);
        var times=results.stream().mapToLong(Measurement::elapsedMs).sorted().toArray();
        var report=new LinkedHashMap<String,Object>();report.put("scenario","grades-sustained-30s");report.put("users",population);report.put("requests",results.size());
        report.put("arrivalSpreadMs",rampMs);
        report.put("elapsedMs",ms(begin));report.put("completedPerSecond",Math.round(results.size()*100000.0/Math.max(1,ms(begin)))/100.0);
        report.put("p50Ms",percentile(times,0.5));report.put("p95Ms",percentile(times,0.95));report.put("p99Ms",percentile(times,0.99));
        report.put("attempts",results.stream().mapToInt(Measurement::attempts).sum());report.put("busy503",results.stream().mapToInt(Measurement::busy).sum());
        report.put("limited429",results.stream().mapToInt(Measurement::limited).sum());report.put("failures",results.stream().filter(m->!m.error().isEmpty()).count());
        report.put("errors",results.stream().filter(m->!m.error().isEmpty()).map(Measurement::error).distinct().toList());
        reports.add(report);System.out.println("PEAK result "+json.writeValueAsString(report));writeReport(population);
        assertThat(report.get("failures")).isEqualTo(0L);
    }
    void writeReport(int population)throws Exception {
        var report=new LinkedHashMap<String,Object>();report.put("timestamp",Instant.now().toString());report.put("population",population);
        report.put("os",System.getProperty("os.name"));report.put("java",System.getProperty("java.version"));report.put("processors",Runtime.getRuntime().availableProcessors());
        report.put("maxHeapBytes",Runtime.getRuntime().maxMemory());report.put("bcryptCost",12);
        report.put("database",jdbc.queryForObject("SELECT DATABASE()",String.class));report.put("mysql",jdbc.queryForObject("SELECT VERSION()",String.class));
        report.put("poolSize",((com.zaxxer.hikari.HikariDataSource)jdbc.getDataSource()).getMaximumPoolSize());
        report.put("notes","Loopback, one JVM server plus HTTP load generator, isolated synthetic database; latency includes explicit 503 retries/backoff; not 1000 requests/second or a production SLA.");
        report.put("scenarios",reports);
        Path output=Path.of(System.getProperty("campus.loadReport","../.runtime/peak-load-results.json")).toAbsolutePath();
        Files.createDirectories(output.getParent());Files.writeString(output,json.writerWithDefaultPrettyPrinter().writeValueAsString(report));
    }
    static long ms(long start){return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);}
    static long percentile(long[] data,double percentile){return data[Math.max(0,(int)Math.ceil(data.length*percentile)-1)];}
}
