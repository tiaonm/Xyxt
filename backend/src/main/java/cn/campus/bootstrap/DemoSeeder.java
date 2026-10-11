package cn.campus.bootstrap;

import cn.campus.auth.PasswordPolicy;
import cn.campus.identity.UserMapper;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("demo")
public class DemoSeeder {
    private final JdbcTemplate jdbc;
    private final UserMapper users;
    private final PasswordEncoder passwords;
    public DemoSeeder(JdbcTemplate jdbc, UserMapper users, PasswordEncoder passwords) { this.jdbc=jdbc; this.users=users; this.passwords=passwords; }
    @Transactional
    public void seed(String password) {
        if (!"campus".equals(jdbc.queryForObject("SELECT DATABASE()",String.class)))
            throw new IllegalStateException("Demo seed is restricted to the local campus schema");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM major WHERE code='DEMO-CS'",Long.class) > 0) return;
        PasswordPolicy.check(password);
        String hash = passwords.encode(password);
        jdbc.update("INSERT INTO major(code,name) VALUES('DEMO-CS','计算机科学与技术'),('DEMO-DS','数据科学与大数据技术')");
        long cs=id("SELECT id FROM major WHERE code='DEMO-CS'");
        long ds=id("SELECT id FROM major WHERE code='DEMO-DS'");
        jdbc.update("INSERT INTO school_class(code,name,major_id,entry_year) VALUES('DEMO-C1','计算机2024级1班',?,2024),('DEMO-C2','计算机2024级2班',?,2024),('DEMO-C3','数据科学2024级1班',?,2024)",cs,cs,ds);
        long[] classes={id("SELECT id FROM school_class WHERE code='DEMO-C1'"),id("SELECT id FROM school_class WHERE code='DEMO-C2'"),id("SELECT id FROM school_class WHERE code='DEMO-C3'")};
        jdbc.update("INSERT INTO curriculum_plan(major_id,entry_year,elective_credit_target) VALUES(?,2024,12),(?,2024,12)",cs,ds);
        long[] teachers=new long[3];
        String[] names={"林知远","周明悦","陈亦川"};
        for (int i=0;i<3;i++) {
            String username="demo_teacher"+(i+1); users.insert(username,hash,"TEACHER",true);
            jdbc.update("INSERT INTO teacher(user_id,teacher_no,name) VALUES(?,?,?)",users.byUsername(username).id(),"DEMO-T"+(i+1),names[i]);
            teachers[i]=id("SELECT id FROM teacher WHERE teacher_no=?","DEMO-T"+(i+1));
        }
        long[] students=new long[12];
        for (int i=0;i<12;i++) {
            String suffix=String.format("%02d",i+1), username="demo_student"+suffix;
            users.insert(username,hash,"STUDENT",true);
            jdbc.update("INSERT INTO student(user_id,student_no,name,class_id) VALUES(?,?,?,?)",users.byUsername(username).id(),"DEMO-S"+suffix,"演示学生"+suffix,classes[i%3]);
            students[i]=id("SELECT id FROM student WHERE student_no=?","DEMO-S"+suffix);
        }
        LocalDate monday=LocalDate.now(ZoneId.of("Asia/Shanghai")).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        Instant now=Instant.now();
        long current=term("DEMO-CURRENT","演示当前学期",monday,now.minus(Duration.ofDays(7)),now.plus(Duration.ofDays(30)),"ACTIVE");
        long history=term("DEMO-HISTORY","演示历史学期",monday.minusWeeks(24),now.minus(Duration.ofDays(180)),now.minus(Duration.ofDays(150)),"ARCHIVED");
        for (long termId:new long[]{current,history}) for (int p=1;p<=12;p++) {
            LocalTime start=LocalTime.of(8,0).plusMinutes((p-1)*50L);
            jdbc.update("INSERT INTO period_definition(term_id,period_no,start_time,end_time) VALUES(?,?,?,?)",termId,p,start,start.plusMinutes(45));
        }
        jdbc.update("INSERT INTO interest_tag(code,name) VALUES('PROGRAMMING','编程实践'),('DATA','数据分析'),('ART','艺术设计')");
        long programming=id("SELECT id FROM interest_tag WHERE code='PROGRAMMING'");
        jdbc.update("INSERT INTO student_interest(student_id,tag_id) VALUES(?,?)",students[0],programming);
        String[] courseNames={"程序设计基础","数据结构","数据库原理","人工智能导论","数字摄影","网页设计","数据可视化","软件工程实践"};
        long[] courses=new long[8], offerings=new long[8];
        for(int i=0;i<8;i++) {
            jdbc.update("INSERT INTO course(code,name,description,credits,category) VALUES(?,?,?,2.0,?)","DEMO-K"+(i+1),courseNames[i],"虚构教学演示课程，用于验证系统流程。",i==0?"REQUIRED":"ELECTIVE");
            courses[i]=id("SELECT id FROM course WHERE code=?","DEMO-K"+(i+1));
            if(i<4) jdbc.update("INSERT INTO course_tag(course_id,tag_id) VALUES(?,?)",courses[i],programming);
            int capacity=i==4?1:30;
            String status=i==7?"CLOSED":"PUBLISHED";
            jdbc.update("INSERT INTO course_offering(code,course_id,term_id,teacher_id,capacity,credit_snapshot,category_snapshot,status) VALUES(?,?,?,?,?,2.0,?,?)","DEMO-O"+(i+1),courses[i],current,teachers[i%3],capacity,i==0?"REQUIRED":"ELECTIVE",status);
            offerings[i]=id("SELECT id FROM course_offering WHERE code=?","DEMO-O"+(i+1));
            // Courses 2 and 3 overlap for students but use different teachers and rooms.
            int weekday=i==2?2:(i%5+1);
            int startPeriod=i==2?1:(i<5?1:5);
            jdbc.update("INSERT INTO offering_slot(offering_id,weekday,start_period,end_period,classroom) VALUES(?,?,?,?,?)",offerings[i],weekday,startPeriod,startPeriod+1,"教学楼"+(i+1)+"01");
            long slot=id("SELECT id FROM offering_slot WHERE offering_id=?",offerings[i]);
            for(int week=1;week<=16;week++) jdbc.update("INSERT INTO offering_slot_week(slot_id,week_no) VALUES(?,?)",slot,week);
        }
        jdbc.update("INSERT INTO course_prerequisite(course_id,prerequisite_course_id) VALUES(?,?)",courses[1],courses[0]);
        jdbc.update("INSERT INTO offering_prerequisite(offering_id,prerequisite_course_id) VALUES(?,?)",offerings[1],courses[0]);
        jdbc.update("INSERT INTO enrollment(student_id,offering_id) VALUES(?,?)",students[1],offerings[4]);
        jdbc.update("INSERT INTO enrollment(student_id,offering_id) VALUES(?,?)",students[0],offerings[2]);
        jdbc.update("INSERT INTO course_offering(code,course_id,term_id,teacher_id,capacity,credit_snapshot,category_snapshot,status) VALUES('DEMO-OLD',?,?,?,30,2.0,'REQUIRED','CLOSED')",courses[0],history,teachers[0]);
        long oldOffering=id("SELECT id FROM course_offering WHERE code='DEMO-OLD'");
        for(int i=0;i<2;i++) {
            jdbc.update("INSERT INTO enrollment(student_id,offering_id) VALUES(?,?)",students[i],oldOffering);
            long enrollment=id("SELECT id FROM enrollment WHERE student_id=? AND offering_id=?",students[i],oldOffering);
            jdbc.update("INSERT INTO grade(enrollment_id,score,published_at,updated_by) VALUES(?,?,?,?)",enrollment,i==0?85:52,Timestamp.from(now.minus(Duration.ofDays(90))),users.byUsername("demo_teacher1").id());
        }
    }
    private long term(String code,String name,LocalDate start,Instant selectionStart,Instant selectionEnd,String status) {
        jdbc.update("INSERT INTO term(code,name,start_date,week_count,selection_start,selection_end,drop_end,grading_start,status) VALUES(?,?,?,16,?,?,?,?,?)",code,name,Date.valueOf(start),Timestamp.from(selectionStart),Timestamp.from(selectionEnd),Timestamp.from(selectionEnd.plus(Duration.ofDays(7))),Timestamp.from(selectionEnd.plus(Duration.ofDays(8))),status);
        return id("SELECT id FROM term WHERE code=?",code);
    }
    private long id(String sql,Object... args) { return jdbc.queryForObject(sql,Long.class,args); }
}
