package cn.campus;

import cn.campus.academic.*;
import cn.campus.auth.CampusPrincipal;
import cn.campus.common.BusinessException;
import cn.campus.notification.NotificationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AcademicIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired CampusStore db;
    @Autowired CatalogService catalog;
    @Autowired OfferingService offerings;
    @Autowired EnrollmentService enrollments;
    @Autowired GradeService grades;
    @Autowired NotificationService notices;
    @Autowired cn.campus.identity.UserService users;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
    @Autowired ReadModelVersion readVersion;
    CampusPrincipal admin,teacher,otherTeacher,student,otherStudent;
    long major,schoolClass,term,teacherId,otherTeacherId;
    int serial;
    @Test void independentEnrollmentsProceedWhileAnotherOfferingIsLocked()throws Exception{
        long first=normal(),second=offering(course(),otherTeacherId,10,slot(2,1,2,"R2",1));
        CountDownLatch locked=new CountDownLatch(1),release=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var holder=pool.submit(()->new org.springframework.transaction.support.TransactionTemplate(transactions).execute(status->{
                db.sharedGate();db.lockStudent(enrollments.student(student).id("id"));db.lockOffering(first);locked.countDown();
                try{if(!release.await(5,TimeUnit.SECONDS))throw new IllegalStateException("timeout");}catch(InterruptedException ex){throw new RuntimeException(ex);}return null;
            }));
            try{
                assertThat(locked.await(5,TimeUnit.SECONDS)).isTrue();
                assertThat(pool.submit(()->enroll(otherStudent,second)).get(2,TimeUnit.SECONDS)).isPositive();
            }finally{release.countDown();}
            holder.get(5,TimeUnit.SECONDS);
        }
    }
    @Test void cachedGradesAreIsolatedAndPublicationAndCorrectionInvalidateImmediately(){
        long o=normal(),e=enroll(student,o);enroll(otherStudent,o);grading();
        long other=db.one("SELECT id FROM enrollment WHERE offering_id=? AND student_id=?",o,enrollments.student(otherStudent).id("id")).id("id");
        save(o,entry(e,"81",0),entry(other,"63",0));
        assertThat(json.valueToTree(grades.studentGrades(student,term,1,20)).get("total").asInt()).isZero();
        grades.publish(teacher,o);
        assertThat(json.valueToTree(grades.studentGrades(student,term,1,20)).at("/items/0/score").asInt()).isEqualTo(81);
        assertThat(json.valueToTree(grades.studentGrades(otherStudent,term,1,20)).at("/items/0/score").asInt()).isEqualTo(63);
        var g=db.one("SELECT * FROM grade WHERE enrollment_id=?",e);
        grades.correct(teacher,o,g.id("id"),new GradeService.Correction(new BigDecimal("88"),g.id("version"),"复核"));
        assertThat(json.valueToTree(grades.studentGrades(student,term,1,20)).at("/items/0/score").asInt()).isEqualTo(88);
        db.update("UPDATE student SET enabled=FALSE WHERE user_id=?",student.id());
        error("NOT_FOUND",()->grades.studentGrades(student,term,1,20));
    }
    @Test void cacheVersionAdvancesOnlyWhenTransactionCommits(){
        long before=readVersion.current();var tx=new org.springframework.transaction.support.TransactionTemplate(transactions);
        tx.execute(status->{db.update("UPDATE term SET name='rolled back' WHERE id=?",term);assertThat(readVersion.current()).isEqualTo(before);status.setRollbackOnly();return null;});
        assertThat(readVersion.current()).isEqualTo(before);
        tx.execute(status->{db.update("UPDATE term SET name='committed' WHERE id=?",term);db.update("UPDATE term SET name='committed twice' WHERE id=?",term);assertThat(readVersion.current()).isEqualTo(before);return null;});
        assertThat(readVersion.current()).isEqualTo(before+1);
    }

    @BeforeEach void setup(){
        TestData.reset(jdbc);serial=0;
        admin=user("ADMIN");teacher=user("TEACHER");otherTeacher=user("TEACHER");
        major=db.insert("INSERT INTO major(code,name) VALUES('M','测试专业')");
        schoolClass=db.insert("INSERT INTO school_class(code,name,major_id,entry_year) VALUES('C','测试班级',?,2026)",major);
        teacherId=db.insert("INSERT INTO teacher(user_id,teacher_no,name) VALUES(?,'T1','教师甲')",teacher.id());
        otherTeacherId=db.insert("INSERT INTO teacher(user_id,teacher_no,name) VALUES(?,'T2','教师乙')",otherTeacher.id());
        student=newStudent();otherStudent=newStudent();
        term=newTerm("ACTIVE",LocalDate.now().minusDays(10));
    }
    CampusPrincipal user(String role){String name="u"+(++serial);long id=db.insert("INSERT INTO sys_user(username,password_hash,role,must_change_password) VALUES(?,'unused-test-hash',?,FALSE)",name,role);return new CampusPrincipal(id,name,role,0);}
    CampusPrincipal newStudent(){var p=user("STUDENT");db.insert("INSERT INTO student(user_id,student_no,name,class_id) VALUES(?,?,?,?)",p.id(),"S"+serial,"学生"+serial,schoolClass);return p;}
    long newTerm(String status,LocalDate start){
        long id=db.insert("INSERT INTO term(code,name,start_date,week_count,selection_start,selection_end,drop_end,grading_start,status) VALUES(?,?,?,16,DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 DAY),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 1 DAY),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 2 DAY),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 3 DAY),?)","TERM"+(++serial),"测试学期",start,status);
        for(int i=1;i<=8;i++)db.update("INSERT INTO period_definition(term_id,period_no,start_time,end_time) VALUES(?,?,?,?)",id,i,LocalTime.of(7+i,0),LocalTime.of(7+i,45));return id;
    }
    long course(){return db.insert("INSERT INTO course(code,name,credits,category) VALUES(?,?,3,'ELECTIVE')","COURSE"+(++serial),"课程"+serial);}
    ScheduleService.Slot slot(int day,int start,int end,String room,Integer... weeks){return new ScheduleService.Slot(day,start,end,room,List.of(weeks));}
    long draft(long course,long teacher,long term,int capacity,ScheduleService.Slot...slots){var r=offerings.save(admin,null,new OfferingService.Save("O"+(++serial),course,term,teacher,capacity,List.of(),List.of(),List.of(slots),null));return Long.parseLong(r.get("id").toString());}
    long offering(long course,long teacher,int capacity,ScheduleService.Slot...slots){long id=draft(course,teacher,term,capacity,slots);offerings.transition(admin,id,"publish",0,null);return id;}
    long normal(){return offering(course(),teacherId,30,slot(1,1,2,"R1",1,2,3));}
    long enroll(CampusPrincipal p,long offering){return Long.parseLong(enrollments.enroll(p,offering).get("id").toString());}
    void grading(){db.update("UPDATE term SET selection_start=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 4 DAY),selection_end=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 3 DAY),drop_end=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 2 DAY),grading_start=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 DAY) WHERE id=?",term);}
    GradeService.Entry entry(long id,String score,long version){return new GradeService.Entry(id,score==null?null:new BigDecimal(score),version);}
    void save(long offering,GradeService.Entry...entries){grades.save(teacher,offering,new GradeService.Batch(List.of(entries)));}
    void error(String code,org.assertj.core.api.ThrowableAssert.ThrowingCallable action){assertThatThrownBy(action).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.code()).isEqualTo(code));}
    MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request,CampusPrincipal actor){return request.with(authentication(new UsernamePasswordAuthenticationToken(actor,null,List.of(new SimpleGrantedAuthority("ROLE_"+actor.role()))))).with(csrf());}
    MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request,CampusPrincipal actor,Object body)throws Exception{return as(request,actor).contentType("application/json").content(json.writeValueAsBytes(body));}
    Map<String,Object> courseBody(long id){return new LinkedHashMap<>(Map.of("code","EDIT"+id,"name","已修改课程","credits",5,"category","REQUIRED","version",db.one("SELECT version FROM course WHERE id=?",id).id("version")));}
    Map<String,Object> termBody(String state){var r=db.one("SELECT * FROM term WHERE id=?",term);Map<String,Object>b=new LinkedHashMap<>();b.put("code",r.text("code"));b.put("name",r.text("name"));b.put("startDate",r.get("start_date").toString());b.put("weekCount",r.number("week_count"));b.put("selectionStart",r.instant("selection_start").toString());b.put("selectionEnd",r.instant("selection_end").toString());b.put("dropEnd",r.instant("drop_end").toString());b.put("gradingStart",r.instant("grading_start").toString());b.put("creditLimit",r.decimal("credit_limit"));b.put("passScore",r.decimal("pass_score"));b.put("status",state);b.put("version",r.id("version"));return b;}
    OfferingService.Save edit(long id,int capacity,List<ScheduleService.Slot> slots){var r=db.one("SELECT * FROM course_offering WHERE id=?",id);return new OfferingService.Save(r.text("code"),r.id("course_id"),r.id("term_id"),r.id("teacher_id"),capacity,List.of(),List.of(),slots,r.id("version"));}

    @Test void httpFlowEnforcesRoleAndDataOwnership() throws Exception {
        long o=normal();
        mvc.perform(body(post("/api/student/enrollments"),student,Map.of("offeringId",String.valueOf(o)))).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").isString());
        mvc.perform(as(get("/api/student/timetable").param("termId",""+term).param("week","1"),student)).andExpect(status().isOk()).andExpect(jsonPath("$.data.offerings.length()").value(1));
        mvc.perform(as(get("/api/teacher/offerings/"+o+"/students"),otherTeacher)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/admin/students"),student)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/admin/dashboard").param("termId",""+term),admin)).andExpect(status().isOk()).andExpect(jsonPath("$.data.enrollmentCount").value(1));
        long e=db.one("SELECT id FROM enrollment WHERE offering_id=?",o).id("id");
        mvc.perform(as(post("/api/student/enrollments/"+e+"/drop"),otherStudent)).andExpect(status().isNotFound());
    }
    @Test void duplicateSubmissionAndDropAreIdempotentButReselectChecksCapacity(){
        long o=offering(course(),teacherId,1,slot(1,1,2,"R",1));long e=enroll(student,o);assertThat(enroll(student,o)).isEqualTo(e);
        assertThat(db.count("SELECT COUNT(*) FROM notification")).isEqualTo(1);
        enrollments.drop(student,e);enrollments.drop(student,e);
        assertThat(db.count("SELECT COUNT(*) FROM notification")).isEqualTo(2);
        enroll(otherStudent,o);error("ENROLLMENT_FULL",()->enroll(student,o));
        enrollments.drop(otherStudent,db.one("SELECT id FROM enrollment WHERE student_id=?",enrollments.student(otherStudent).id("id")).id("id"));
        assertThat(enroll(student,o)).isEqualTo(e);assertThat(db.count("SELECT COUNT(*) FROM enrollment")).isEqualTo(2);
    }
    @Test void twentyStudentsRaceForLastSeat()throws Exception{
        long o=offering(course(),teacherId,1,slot(1,1,2,"R",1));var actors=new ArrayList<CampusPrincipal>();for(int i=0;i<20;i++)actors.add(newStudent());
        var results=race(actors.stream().<Supplier<String>>map(p->()->{try{enroll(p,o);return "OK";}catch(BusinessException ex){return ex.code();}}).toList());
        assertThat(results.stream().filter("OK"::equals).count()).isEqualTo(1);assertThat(results.stream().filter("ENROLLMENT_FULL"::equals).count()).isEqualTo(19);
        assertThat(db.count("SELECT COUNT(*) FROM enrollment WHERE status='ENROLLED'")).isEqualTo(1);
        assertThat(db.count("SELECT COUNT(*) FROM notification WHERE event_type='ENROLLMENT_CREATED'")).isEqualTo(1);
    }
    List<String> race(List<Supplier<String>> tasks)throws Exception{
        CountDownLatch ready=new CountDownLatch(tasks.size()),start=new CountDownLatch(1);long begin=System.nanoTime();
        try(var pool=Executors.newFixedThreadPool(tasks.size())){
            var futures=tasks.stream().map(task->pool.submit(()->{ready.countDown();if(!start.await(10,TimeUnit.SECONDS))throw new IllegalStateException("start timeout");return task.get();})).toList();
            assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();start.countDown();List<String> results=new ArrayList<>();for(var f:futures)results.add(f.get(30,TimeUnit.SECONDS));
            System.out.println("Academic concurrency: requests="+tasks.size()+", elapsedMs="+TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-begin)+", results="+results);return results;
        }finally{start.countDown();}
    }
    @Test void sameStudentRacingConflictingCoursesOnlyGetsOne()throws Exception{
        long a=normal(),b=offering(course(),otherTeacherId,20,slot(1,2,3,"OTHER",3,4));
        var result=race(List.of(()->attempt(student,a),()->attempt(student,b)));assertThat(result).containsExactlyInAnyOrder("OK","SCHEDULE_CONFLICT");
    }
    String attempt(CampusPrincipal p,long o){try{enroll(p,o);return "OK";}catch(BusinessException ex){return ex.code();}}
    @Test void nonOverlappingWeeksAreAllowedAndSingleIntersectionBlocked(){
        long a=normal(),b=offering(course(),otherTeacherId,20,slot(1,1,2,"OTHER",4,5));enroll(student,a);enroll(student,b);
        long c=offering(course(),otherTeacherId,20,slot(1,2,3,"THIRD",3));error("SCHEDULE_CONFLICT",()->enroll(student,c));
        assertThat(db.count("SELECT COUNT(*) FROM enrollment")).isEqualTo(2);
    }
    @Test void teacherAndRoomConflictPreventPublication(){
        normal();long a=draft(course(),teacherId,term,20,slot(1,2,3,"OTHER",3));error("TIME_CONFLICT",()->offerings.transition(admin,a,"publish",0,null));
        long b=draft(course(),otherTeacherId,term,20,slot(1,2,3,"r1",3));error("TIME_CONFLICT",()->offerings.transition(admin,b,"publish",0,null));
        assertThat(db.one("SELECT status FROM course_offering WHERE id=?",a).text("status")).isEqualTo("DRAFT");
    }
    @Test void reschedulingIsAtomicWhenItWouldConflictForStudents(){
        long a=normal(),b=offering(course(),otherTeacherId,20,slot(2,1,2,"OTHER",1));enroll(student,a);enroll(student,b);
        var desired=edit(b,21,List.of(slot(1,1,2,"OTHER",1)));long noticesBefore=db.count("SELECT COUNT(*) FROM notification");
        error("STUDENT_TIME_CONFLICT",()->offerings.save(admin,b,desired));assertThat(db.one("SELECT capacity FROM course_offering WHERE id=?",b).id("capacity")).isEqualTo(20);
        assertThat(db.one("SELECT weekday FROM offering_slot WHERE offering_id=?",b).number("weekday")).isEqualTo(2);assertThat(db.count("SELECT COUNT(*) FROM notification")).isEqualTo(noticesBefore);
    }
    @Test void capacityCannotShrinkBelowEnrolledAndPublishedScopeIsFrozen(){
        long o=normal();enroll(student,o);enroll(otherStudent,o);
        error("CAPACITY_TOO_SMALL",()->offerings.save(admin,o,edit(o,1,List.of(slot(1,1,2,"R1",1)))));
        offerings.save(admin,o,edit(o,40,List.of(slot(1,1,2,"R1",1))));assertThat(offerings.detail(o).get("capacity")).isEqualTo(40);
        var b=edit(o,40,List.of(slot(1,1,2,"R1",1)));error("SCOPE_FROZEN",()->offerings.save(admin,o,new OfferingService.Save(b.code(),b.courseId(),b.termId(),b.teacherId(),40,List.of(major),List.of(),b.slots(),b.version())));
    }
    @Test void timeWindowsAndArchiveRejectSelectionAndDrop(){
        long o=normal();db.update("UPDATE term SET selection_start=DATE_ADD(UTC_TIMESTAMP(),INTERVAL 1 HOUR) WHERE id=?",term);error("SELECTION_CLOSED",()->enroll(student,o));
        db.update("UPDATE term SET selection_start=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 DAY) WHERE id=?",term);long e=enroll(student,o);grading();error("SELECTION_CLOSED",()->enroll(otherStudent,o));error("DROP_CLOSED",()->enrollments.drop(student,e));
        db.update("UPDATE term SET status='ARCHIVED' WHERE id=?",term);error("TERM_NOT_ACTIVE",()->enroll(otherStudent,o));
    }
    @Test void leftClosedRightOpenWindowAtExactBoundaries(){Instant start=Instant.parse("2026-01-01T00:00:00Z"),end=start.plusSeconds(60);assertThat(EnrollmentService.inWindow(start,start,end)).isTrue();assertThat(EnrollmentService.inWindow(start.minusNanos(1),start,end)).isFalse();assertThat(EnrollmentService.inWindow(end.minusNanos(1),start,end)).isTrue();assertThat(EnrollmentService.inWindow(end,start,end)).isFalse();}
    @Test void sameCourseDifferentSectionsCannotBeSelectedTogether(){long c=course();long a=offering(c,teacherId,20,slot(1,1,2,"A",1)),b=offering(c,otherTeacherId,20,slot(2,1,2,"B",1));enroll(student,a);error("ALREADY_ENROLLED_COURSE",()->enroll(student,b));}
    @Test void scopeAndCreditLimitAreEnforced(){
        long o=normal();db.update("INSERT INTO offering_entry_year VALUES(?,2025)",o);error("SCOPE_MISMATCH",()->enroll(student,o));
        db.update("DELETE FROM offering_entry_year WHERE offering_id=?",o);long otherMajor=db.insert("INSERT INTO major(code,name) VALUES('OTHER','其他专业')");db.update("INSERT INTO offering_major VALUES(?,?)",o,otherMajor);error("SCOPE_MISMATCH",()->enroll(student,o));
        db.update("DELETE FROM offering_major WHERE offering_id=?",o);db.update("UPDATE term SET credit_limit=2 WHERE id=?",term);error("CREDIT_LIMIT",()->enroll(student,o));
    }
    @Test void prerequisitesRequireEarlierTermPublishedPassingGrade(){
        long prerequisite=course(),advanced=course();catalog.prerequisites(admin,advanced,0,List.of(prerequisite));
        long target=offering(advanced,teacherId,20,slot(1,1,2,"A",1));error("PREREQUISITE_NOT_MET",()->enroll(student,target));
        long history=newTerm("ACTIVE",LocalDate.now().minusYears(1));long previous=draft(prerequisite,otherTeacherId,history,20,slot(2,1,2,"B",1));offerings.transition(admin,previous,"publish",0,null);long e=enroll(student,previous);
        long g=db.insert("INSERT INTO grade(enrollment_id,score,updated_by) VALUES(?,60,?)",e,otherTeacher.id());error("PREREQUISITE_NOT_MET",()->enroll(student,target));
        db.update("UPDATE grade SET published_at=UTC_TIMESTAMP(),score=59 WHERE id=?",g);error("PREREQUISITE_NOT_MET",()->enroll(student,target));
        db.update("UPDATE grade SET score=60 WHERE id=?",g);db.update("UPDATE term SET start_date=(SELECT start_date FROM (SELECT start_date FROM term WHERE id=?) x) WHERE id=?",term,history);error("PREREQUISITE_NOT_MET",()->enroll(student,target));
        db.update("UPDATE term SET start_date=? WHERE id=?",LocalDate.now().minusYears(1),history);assertThat(enroll(student,target)).isPositive();
    }
    @Test void publishedOfferingKeepsCreditAndPrerequisiteSnapshots(){
        long c=course(),p=course();long o=offering(c,teacherId,20,slot(1,1,2,"A",1));catalog.save(admin,"courses",c,courseBody(c));catalog.prerequisites(admin,c,1,List.of(p));
        assertThat(db.one("SELECT credit_snapshot FROM course_offering WHERE id=?",o).decimal("credit_snapshot")).isEqualByComparingTo("3");assertThat(db.count("SELECT COUNT(*) FROM offering_prerequisite WHERE offering_id=?",o)).isZero();enroll(student,o);
    }
    @Test void prerequisitesRejectCyclesWithoutPartialChanges(){long a=course(),b=course(),c=course();catalog.prerequisites(admin,a,0,List.of(b));catalog.prerequisites(admin,b,0,List.of(c));error("PREREQUISITE_CYCLE",()->catalog.prerequisites(admin,c,0,List.of(a)));assertThat(db.count("SELECT COUNT(*) FROM course_prerequisite WHERE course_id=?",c)).isZero();error("PREREQUISITE_CYCLE",()->catalog.prerequisites(admin,c,0,List.of(c)));}
    @Test void cancellationIsIdempotentAndRemovesTimetable(){long o=normal();enroll(student,o);offerings.transition(admin,o,"cancel",1,"教学调整");long n=db.count("SELECT COUNT(*) FROM notification");offerings.transition(admin,o,"cancel",1,"教学调整");assertThat(db.count("SELECT COUNT(*) FROM notification")).isEqualTo(n);assertThat(db.one("SELECT status FROM enrollment WHERE offering_id=?",o).text("status")).isEqualTo("CANCELLED");assertThat(json.valueToTree(enrollments.timetable(student,term,null)).path("offerings")).isEmpty();}
    @Test void gradingWindowAndTeacherOwnershipAreEnforced(){long o=normal();long e=enroll(student,o);error("GRADING_NOT_STARTED",()->save(o,entry(e,"90",0)));grading();error("NOT_FOUND",()->grades.save(otherTeacher,o,new GradeService.Batch(List.of(entry(e,"90",0)))));assertThat(db.count("SELECT COUNT(*) FROM grade")).isZero();}
    @Test void scoresZeroHundredAndNullHaveDifferentMeaning(){long o=normal(),a=enroll(student,o),b=enroll(otherStudent,o);grading();save(o,entry(a,"0",0),entry(b,null,0));error("GRADES_INCOMPLETE",()->grades.publish(teacher,o));assertThat(db.count("SELECT COUNT(*) FROM grade WHERE published_at IS NOT NULL")).isZero();save(o,entry(b,"100",1));grades.publish(teacher,o);assertThat(db.count("SELECT COUNT(*) FROM grade WHERE published_at IS NOT NULL")).isEqualTo(2);assertThat(json.valueToTree(grades.statistics(teacher,o)).path("averageScore").decimalValue()).isEqualByComparingTo("50");}
    @Test void mixedForeignOrInvalidScoreRollsBackWholeBatch() throws Exception {
        long o=normal(),e=enroll(student,o),other=offering(course(),otherTeacherId,20,slot(2,1,2,"B",1)),foreign=enroll(otherStudent,other);grading();
        mvc.perform(body(put("/api/teacher/offerings/"+o+"/grades"),teacher,new GradeService.Batch(List.of(entry(e,"80",0),entry(foreign,"90",0))))).andExpect(status().isNotFound()).andExpect(jsonPath("$.fieldErrors[0].field").value("entries[1].enrollmentId"));
        assertThat(db.count("SELECT COUNT(*) FROM grade")).isZero();
        mvc.perform(body(put("/api/teacher/offerings/"+o+"/grades"),teacher,new GradeService.Batch(List.of(entry(e,"100.1",0))))).andExpect(status().isBadRequest());assertThat(db.count("SELECT COUNT(*) FROM grade")).isZero();
    }
    @Test void staleOrDuplicateBatchEntriesCannotOverwriteOtherRows(){long o=normal(),a=enroll(student,o),b=enroll(otherStudent,o);grading();save(o,entry(a,"80",0),entry(b,"70",0));save(o,entry(a,"81",1));error("GRADE_BATCH_CONFLICT",()->save(o,entry(b,"90",1),entry(a,"99",1)));assertThat(db.one("SELECT score FROM grade WHERE enrollment_id=?",b).decimal("score")).isEqualByComparingTo("70");error("GRADE_BATCH_CONFLICT",()->save(o,entry(b,"90",1),entry(b,"91",1)));}
    @Test void studentOnlySeesOwnPublishedGradesAndPublicationIsIdempotent()throws Exception {
        long o=normal(),a=enroll(student,o),b=enroll(otherStudent,o);grading();save(o,entry(a,"80",0),entry(b,"90",0));
        mvc.perform(as(get("/api/student/grades"),student)).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));grades.publish(teacher,o);long n=db.count("SELECT COUNT(*) FROM notification");grades.publish(teacher,o);assertThat(db.count("SELECT COUNT(*) FROM notification")).isEqualTo(n);
        mvc.perform(as(get("/api/student/grades"),student)).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].score").value(80));
        error("PUBLISHED_GRADES_EXIST",()->offerings.transition(admin,o,"cancel",1,"取消"));assertThat(db.count("SELECT COUNT(*) FROM enrollment WHERE status='ENROLLED'")).isEqualTo(2);
    }
    @Test void publishedCorrectionRequiresReasonVersionAndKeepsAudit(){long o=normal(),e=enroll(student,o);grading();save(o,entry(e,"60",0));grades.publish(teacher,o);long g=db.one("SELECT id FROM grade WHERE enrollment_id=?",e).id("id");error("REASON_REQUIRED",()->grades.correct(teacher,o,g,new GradeService.Correction(new BigDecimal("85"),2L," ")));var result=json.valueToTree(grades.correct(teacher,o,g,new GradeService.Correction(new BigDecimal("85"),2L,"核对试卷")));assertThat(result.path("largeChange").asBoolean()).isTrue();error("VERSION_CONFLICT",()->grades.correct(teacher,o,g,new GradeService.Correction(new BigDecimal("90"),2L,"旧页面")));assertThat(db.count("SELECT COUNT(*) FROM grade_change")).isEqualTo(1);assertThat(db.one("SELECT before_score FROM grade_change WHERE grade_id=?",g).decimal("before_score")).isEqualByComparingTo("60");assertThat(db.count("SELECT COUNT(*) FROM audit_log WHERE event_type='GRADE_CORRECTED' AND before_data IS NOT NULL AND after_data IS NOT NULL")).isEqualTo(1);error("GRADE_BATCH_CONFLICT",()->save(o,entry(e,"90",3)));}
    @Test void emptyPublishedStatisticsUsesNullNotZero(){long o=normal();enroll(student,o);var r=json.valueToTree(grades.statistics(teacher,o));assertThat(r.path("averageScore").isNull()).isTrue();assertThat(r.path("passRate").isNull()).isTrue();assertThat(r.path("unpublishedCount").asInt()).isEqualTo(1);}
    @Test void archiveRequiresCompletePublishedGradesAndThenFreezesWrites(){long o=normal(),e=enroll(student,o);error("GRADES_PENDING",()->catalog.save(admin,"terms",term,termBody("ARCHIVED")));grading();save(o,entry(e,"90",0));grades.publish(teacher,o);catalog.save(admin,"terms",term,termBody("ARCHIVED"));error("TERM_ARCHIVED",()->offerings.save(admin,o,edit(o,40,List.of(slot(1,1,2,"R1",1)))));error("TERM_ARCHIVED",()->save(o,entry(e,"95",1)));}
    @Test void notificationOwnershipAndRepeatedRead()throws Exception{long o=normal();enroll(student,o);long id=db.one("SELECT id FROM notification WHERE recipient_id=?",student.id()).id("id");mvc.perform(as(post("/api/notifications/"+id+"/read"),otherStudent)).andExpect(status().isNotFound());assertThat(notices.unread(student.id())).isEqualTo(1);notices.read(student.id(),id);var time=db.one("SELECT read_at FROM notification WHERE id=?",id).get("read_at");notices.read(student.id(),id);assertThat(db.one("SELECT read_at FROM notification WHERE id=?",id).get("read_at")).isEqualTo(time);}
    @Test void catalogOptimisticVersionAndForeignKeyProtection()throws Exception{long c=course();var b=courseBody(c);catalog.save(admin,"courses",c,b);error("VERSION_CONFLICT",()->catalog.save(admin,"courses",c,b));mvc.perform(as(delete("/api/admin/classes/"+schoolClass).param("version","0"),admin)).andExpect(status().isConflict());assertThat(db.count("SELECT COUNT(*) FROM school_class WHERE id=?",schoolClass)).isEqualTo(1);}
    @Test void malformedSchedulesAndEmptyPublishAreRejected(){long c=course();error("INVALID_WEEKS",()->draft(c,teacherId,term,20,slot(1,1,2,"R",17)));error("INVALID_WEEKS",()->draft(c,teacherId,term,20,slot(1,1,2,"R",1,1)));long o=draft(c,teacherId,term,20);error("SCHEDULE_REQUIRED",()->offerings.transition(admin,o,"publish",0,null));}
    @Test void publishedPeriodDefinitionsAndTermRulesAreFrozen(){normal();error("SCHEDULE_IN_USE",()->catalog.periods(admin,term,0,List.of(new CatalogService.Period(1,LocalTime.of(8,0),LocalTime.of(9,0)))));var body=termBody("ACTIVE");body.put("passScore",70);error("TERM_RULES_FROZEN",()->catalog.save(admin,"terms",term,body));}
    @Test void twoUnsavedGradePagesCannotOverwriteInitialInsert(){
        long o=normal(),e=enroll(student,o);grading();save(o,entry(e,"65",0));
        error("GRADE_BATCH_CONFLICT",()->save(o,entry(e,"95",0)));
        assertThat(db.one("SELECT score FROM grade WHERE enrollment_id=?",e).decimal("score")).isEqualByComparingTo("65");
    }
    @Test void accountStatusIsSynchronizedWithProfileAndEligibility(){
        long o=normal();users.setStatus(admin,teacher.id(),false);
        assertThat(db.one("SELECT enabled FROM teacher WHERE id=?",teacherId).yes("enabled")).isFalse();
        error("INACTIVE_RECORD",()->enroll(student,o));users.setStatus(admin,teacher.id(),true);enroll(student,o);
        users.setStatus(admin,student.id(),false);assertThat(db.one("SELECT enabled FROM student WHERE user_id=?",student.id()).yes("enabled")).isFalse();
        error("NOT_FOUND",()->enroll(student,o));
    }
    @Test void studentListIncludesTheSameEligibilityAndScheduleAsDetails()throws Exception{
        long o=normal();db.update("UPDATE term SET credit_limit=2 WHERE id=?",term);
        mvc.perform(as(get("/api/student/offerings").param("termId",""+term),student)).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.items[0].eligible").value(false)).andExpect(jsonPath("$.data.items[0].remaining").value(30))
            .andExpect(jsonPath("$.data.items[0].reasons[0].code").value("CREDIT_LIMIT")).andExpect(jsonPath("$.data.items[0].slots[0].weeks[0]").value(1));
        assertThat(json.valueToTree(enrollments.detail(student,o)).path("eligible").asBoolean()).isFalse();
    }
    @Test void omittedVersionAndUnknownFieldsAreRejected()throws Exception{
        long c=course();mvc.perform(body(put("/api/admin/courses/"+c+"/prerequisites"),admin,Map.of("ids",List.of()))).andExpect(status().isBadRequest());
        mvc.perform(body(post("/api/admin/courses"),admin,Map.of("code","BAD","name","课程","credits",2,"category","ELECTIVE","actorId",admin.id()))).andExpect(status().isBadRequest());
    }
    @Test void closedOfferingRejectsNewEnrollmentButAllowsDrop(){
        long o=normal(),e=enroll(student,o);offerings.transition(admin,o,"close",1,null);
        error("OFFERING_UNAVAILABLE",()->enroll(otherStudent,o));assertThat(enrollments.enroll(student,o).get("replayed")).isEqualTo(true);
        enrollments.drop(student,e);assertThat(enrollments.drop(student,e).get("replayed")).isEqualTo(true);
    }
    @Test void teacherCannotCorrectOtherOfferingGradeOrAccessItsStatistics(){
        long o=normal(),e=enroll(student,o);grading();save(o,entry(e,"80",0));grades.publish(teacher,o);
        long g=db.one("SELECT id FROM grade WHERE enrollment_id=?",e).id("id");
        error("NOT_FOUND",()->grades.correct(otherTeacher,o,g,new GradeService.Correction(new BigDecimal("90"),2L,"越权")));
        error("NOT_FOUND",()->grades.statistics(otherTeacher,o));
        assertThat(db.count("SELECT COUNT(*) FROM grade_change")).isZero();
    }
    @Test void successfulScheduleChangeNotifiesAndUpdatesTimetable(){
        long o=normal();enroll(student,o);offerings.save(admin,o,edit(o,30,List.of(slot(3,3,4,"NEW",2))));
        assertThat(db.count("SELECT COUNT(*) FROM notification WHERE event_type='OFFERING_CHANGED'")).isEqualTo(2);
        assertThat(json.valueToTree(enrollments.timetable(student,term,1)).path("offerings")).isEmpty();
        assertThat(json.valueToTree(enrollments.timetable(student,term,2)).path("offerings").get(0).path("slots").get(0).path("weekday").asInt()).isEqualTo(3);
    }
    @Test void invalidPeriodDefinitionsAndCancelReasonAreRejected(){
        error("INVALID_PERIODS",()->catalog.periods(admin,term,0,List.of(new CatalogService.Period(1,LocalTime.of(8,0),LocalTime.of(9,0)),new CatalogService.Period(2,LocalTime.of(8,30),LocalTime.of(9,30)))));
        long o=normal();error("REASON_REQUIRED",()->offerings.transition(admin,o,"cancel",1," "));
        assertThat(db.one("SELECT status FROM course_offering WHERE id=?",o).text("status")).isEqualTo("PUBLISHED");
    }
    @Test void catalogCreatesLinkedProfilesPlansTagsAndActivatesTerm()throws Exception{
        var result=mvc.perform(body(post("/api/admin/students"),admin,Map.of("username","new_student","password","TestProfile2026!","name","新学生","studentNo","NEWS","classId",""+schoolClass))).andExpect(status().isOk()).andReturn();
        long profile=json.readTree(result.getResponse().getContentAsByteArray()).at("/data/id").asLong();
        var p=db.one("SELECT s.*,u.role FROM student s JOIN sys_user u ON u.id=s.user_id WHERE s.id=?",profile);assertThat(p.text("role")).isEqualTo("STUDENT");
        mvc.perform(body(post("/api/admin/teachers"),admin,Map.of("username","new_teacher","password","TestProfile2026!","name","新教师","teacherNo","NEWT"))).andExpect(status().isOk());
        long count=db.count("SELECT COUNT(*) FROM sys_user");
        mvc.perform(body(post("/api/admin/students"),admin,Map.of("username","duplicate_student","password","TestProfile2026!","name","重复学号","studentNo","NEWS","classId",""+schoolClass))).andExpect(status().isConflict());assertThat(db.count("SELECT COUNT(*) FROM sys_user")).isEqualTo(count);
        var plan=catalog.save(admin,"curriculum-plans",null,Map.of("majorId",major,"entryYear",2026,"electiveCreditTarget",18.5));assertThat(plan.get("electiveCreditTarget")).isEqualTo(new BigDecimal("18.5"));
        var tag=catalog.save(admin,"interest-tags",null,Map.of("code","AI","name","人工智能"));long course=course();catalog.tags(admin,course,0,List.of(Long.parseLong(tag.get("id").toString())));
        mvc.perform(as(get("/api/admin/courses/"+course+"/tags"),admin)).andExpect(status().isOk()).andExpect(jsonPath("$.data[0].name").value("人工智能"));
        var b=termBody("PLANNED");b.put("code","NEWTERM");b.remove("version");var created=catalog.save(admin,"terms",null,b);long newId=Long.parseLong(created.get("id").toString());
        b.put("status","ACTIVE");b.put("version",0);catalog.save(admin,"terms",newId,b);assertThat(db.one("SELECT status FROM term WHERE id=?",newId).text("status")).isEqualTo("ACTIVE");
    }
    @Test void threeRolesCompletePublishEnrollGradeAndReadThroughApi()throws Exception{
        long o=draft(course(),teacherId,term,10,slot(4,1,2,"HTTP",1));
        mvc.perform(body(post("/api/admin/offerings/"+o+"/publish"),admin,Map.of("version",0))).andExpect(status().isOk());
        var enrolled=mvc.perform(body(post("/api/student/enrollments"),student,Map.of("offeringId",""+o))).andExpect(status().isOk()).andExpect(jsonPath("$.data.replayed").value(false)).andReturn();
        long e=json.readTree(enrolled.getResponse().getContentAsByteArray()).at("/data/id").asLong();
        var window=termBody("ACTIVE");Instant now=Instant.now();window.put("selectionStart",now.minusSeconds(400).toString());window.put("selectionEnd",now.minusSeconds(300).toString());window.put("dropEnd",now.minusSeconds(200).toString());window.put("gradingStart",now.minusSeconds(100).toString());
        mvc.perform(body(put("/api/admin/terms/"+term),admin,window)).andExpect(status().isOk()).andExpect(jsonPath("$.data.gradingStart").value(org.hamcrest.Matchers.endsWith("Z")));
        mvc.perform(body(put("/api/teacher/offerings/"+o+"/grades"),teacher,new GradeService.Batch(List.of(entry(e,"88.5",0))))).andExpect(status().isOk()).andExpect(jsonPath("$.data[0].version").value(1));
        mvc.perform(as(post("/api/teacher/offerings/"+o+"/grades/publish"),teacher)).andExpect(status().isOk()).andExpect(jsonPath("$.data.publishedCount").value(1));
        mvc.perform(as(get("/api/student/grades"),student)).andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].score").value(88.5));
        mvc.perform(as(get("/api/notifications/unread-count"),student)).andExpect(status().isOk()).andExpect(jsonPath("$.data.count").value(2));
    }
    @Test void changingTeacherRevokesOldOwnershipAndNotifiesBoth(){
        long o=normal();enroll(student,o);var b=edit(o,30,List.of(slot(1,1,2,"R1",1)));
        offerings.save(admin,o,new OfferingService.Save(b.code(),b.courseId(),b.termId(),otherTeacherId,b.capacity(),b.majorIds(),b.entryYears(),b.slots(),b.version()));
        error("NOT_FOUND",()->offerings.teacherOffering(teacher,o));assertThat(offerings.teacherOffering(otherTeacher,o)).isNotNull();
        assertThat(db.count("SELECT COUNT(*) FROM notification WHERE event_type='OFFERING_CHANGED'")).isEqualTo(3);
    }
    @Test void adminCatalogCreateThroughHttpValidatesAndReturnsStringIds()throws Exception{
        mvc.perform(body(post("/api/admin/courses"),admin,Map.of("code","WEB","name","网络课程","credits",2.5,"category","ELECTIVE"))).andExpect(status().isOk()).andExpect(jsonPath("$.data.id").isString()).andExpect(jsonPath("$.data.version").value(0));
        mvc.perform(body(post("/api/admin/courses"),admin,Map.of("code","BAD","name","错误学分","credits",2.3,"category","ELECTIVE"))).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/me/terms"),student)).andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].id").isString());
    }
}
