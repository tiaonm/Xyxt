import java.sql.*;
import java.time.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Explicit local UI fixtures; never runs as part of application startup. */
public class UiDemoFixture {
    static Connection db;
    static long insert(String sql,Object...args)throws Exception {try(var s=db.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS)){for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);s.executeUpdate();try(var keys=s.getGeneratedKeys()){return keys.next()?keys.getLong(1):0;}}}
    static long count(String sql)throws Exception {try(var s=db.createStatement();var r=s.executeQuery(sql)){r.next();return r.getLong(1);}}
    static long term(String code,String name,boolean grading)throws Exception{
        Instant now=Instant.now();long id=insert("INSERT INTO term(code,name,start_date,week_count,selection_start,selection_end,drop_end,grading_start,status) VALUES(?,?,?,16,?,?,?,?,'ACTIVE')",code,name,java.sql.Date.valueOf(LocalDate.now().minusDays(3)),Timestamp.from(now.minusSeconds(86400*10)),Timestamp.from(now.plusSeconds(grading?-86400*3:86400*30)),Timestamp.from(now.plusSeconds(grading?-86400*2:86400*31)),Timestamp.from(now.plusSeconds(grading?-86400:86400*32)));
        for(int p=1;p<=8;p++)insert("INSERT INTO period_definition(term_id,period_no,start_time,end_time) VALUES(?,?,?,?)",id,p,Time.valueOf(LocalTime.of(7+p,0)),Time.valueOf(LocalTime.of(7+p,45)));return id;
    }
    static long offering(String code,String name,long term,long teacher,int day)throws Exception{
        long course=insert("INSERT INTO course(code,name,credits,category,description) VALUES(?,?,2,'ELECTIVE','仅用于本机界面联调的虚构课程')",code,name);
        long id=insert("INSERT INTO course_offering(code,course_id,term_id,teacher_id,capacity,credit_snapshot,category_snapshot,status) VALUES(?,?,?,?,30,2,'ELECTIVE','PUBLISHED')",code,course,term,teacher);
        long slot=insert("INSERT INTO offering_slot(offering_id,weekday,start_period,end_period,classroom) VALUES(?,?,1,2,'实践楼203')",id,day);for(int w=1;w<=16;w++)insert("INSERT INTO offering_slot_week VALUES(?,?)",slot,w);
        insert("INSERT INTO course_tag SELECT ?,id FROM interest_tag WHERE code='PROGRAMMING'",course);return id;
    }
    public static void main(String[]args)throws Exception {
        db=DriverManager.getConnection(System.getenv("DB_URL"),System.getenv("DB_USER"),System.getenv("DB_PASSWORD"));
        try(var connection=db){
            if(!db.getCatalog().equals("campus"))throw new IllegalStateException("UI fixtures require the local campus demo schema");
            if(count("SELECT COUNT(*) FROM major WHERE code='DEMO-CS'")!=1)throw new IllegalStateException("Load explicit demo data first");
            if(count("SELECT COUNT(*) FROM sys_user WHERE username LIKE 'ui_%_stage4'")>0){System.out.println("UI fixture accounts already exist; no data changed.");return;}
            db.setAutoCommit(false);
            try {
                String hash=new BCryptPasswordEncoder(12).encode(System.getenv("UI_TEST_PASSWORD"));
                insert("INSERT INTO sys_user(username,password_hash,role,must_change_password) VALUES('ui_admin_stage4',?,'ADMIN',TRUE)",hash);
                long teacherUser=insert("INSERT INTO sys_user(username,password_hash,role,must_change_password) VALUES('ui_teacher_stage4',?,'TEACHER',TRUE)",hash);
                long teacher=insert("INSERT INTO teacher(user_id,teacher_no,name) VALUES(?,'UI-T4','联调教师')",teacherUser);
                long[] students=new long[2];long classId=count("SELECT id FROM school_class WHERE code='DEMO-C1'");
                for(int i=0;i<2;i++){long u=insert("INSERT INTO sys_user(username,password_hash,role,must_change_password) VALUES(?,?,'STUDENT',TRUE)",i==0?"ui_student_stage4":"ui_student2_stage4",hash);students[i]=insert("INSERT INTO student(user_id,student_no,name,class_id) VALUES(?,?,?,?)",u,"UI-S4-"+i,i==0?"联调学生":"联调同学",classId);insert("INSERT INTO student_interest SELECT ?,id FROM interest_tag WHERE code='PROGRAMMING'",students[i]);}
                long selection=term("UI-SELECT4","界面联调·选课学期",false),grading=term("UI-GRADE4","界面联调·成绩学期",true);
                offering("UI-WEB4","交互网页设计",selection,teacher,1);offering("UI-DATA4","数据探索实践",selection,teacher,3);
                long graded=offering("UI-GRADE4","程序设计实训",grading,teacher,2);for(long s:students)insert("INSERT INTO enrollment(student_id,offering_id) VALUES(?,?)",s,graded);
                db.commit();System.out.println("Created four synthetic UI accounts, two terms and three offerings. Existing demo records unchanged.");
            }catch(Exception e){db.rollback();throw e;}
        }
    }
}
