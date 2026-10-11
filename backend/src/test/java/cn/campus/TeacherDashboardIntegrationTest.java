package cn.campus;

import cn.campus.academic.CampusStore;
import cn.campus.auth.CampusPrincipal;
import java.util.List;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class TeacherDashboardIntegrationTest {
    @Autowired JdbcTemplate jdbc;@Autowired CampusStore db;@Autowired MockMvc mvc;
    CampusPrincipal teacher,other,student;long teacherId,otherTeacherId,studentId,term,anotherTerm,course;int sequence;
    @BeforeEach void setup(){
        TestData.reset(jdbc);sequence=0;
        teacher=user("dashboard_teacher","TEACHER");other=user("other_teacher","TEACHER");student=user("dashboard_student","STUDENT");
        teacherId=db.insert("INSERT INTO teacher(user_id,teacher_no,name) VALUES(?,'T1','本人教师')",teacher.id());
        otherTeacherId=db.insert("INSERT INTO teacher(user_id,teacher_no,name) VALUES(?,'T2','其他教师')",other.id());
        long major=db.insert("INSERT INTO major(code,name) VALUES('M','计算机')");
        long cls=db.insert("INSERT INTO school_class(code,name,major_id,entry_year) VALUES('C','测试班',?,2026)",major);
        studentId=db.insert("INSERT INTO student(user_id,student_no,name,class_id) VALUES(?,'S1','测试学生',?)",student.id(),cls);
        term=newTerm("T1");anotherTerm=newTerm("T2");
        course=db.insert("INSERT INTO course(code,name,credits,category) VALUES('C1','测试课程',2,'ELECTIVE')");
    }
    CampusPrincipal user(String name,String role){long id=db.insert("INSERT INTO sys_user(username,password_hash,role,must_change_password) VALUES(?,'test',?,FALSE)",name,role);return new CampusPrincipal(id,name,role,0);}
    RequestPostProcessor as(CampusPrincipal p){return authentication(new UsernamePasswordAuthenticationToken(p,null,List.of(new SimpleGrantedAuthority("ROLE_"+p.role()))));}
    long newTerm(String code){return db.insert("INSERT INTO term(code,name,start_date,week_count,selection_start,selection_end,drop_end,grading_start,status) VALUES(?,?,CURRENT_DATE(),16,DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 DAY),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 1 DAY),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 2 DAY),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 3 DAY),'ACTIVE')",code,code);}
    long offering(long tr,long teacherKey,String status){return db.insert("INSERT INTO course_offering(code,course_id,term_id,teacher_id,capacity,credit_snapshot,category_snapshot,status) VALUES(?,?,?,?,30,2,'ELECTIVE',?)","O"+(++sequence),course,tr,teacherKey,status);}
    void enroll(long offering,String status){db.insert("INSERT INTO enrollment(student_id,offering_id,status) VALUES(?,?,?)",studentId,offering,status);}

    @Test void countsIncludeOfferingsBeyondFirstHundredAndMatchDetails()throws Exception{
        for(int i=0;i<110;i++){
            long o=offering(term,teacherId,i<105?"PUBLISHED":i<109?"DRAFT":"CLOSED");
            if(i==0||i==109)enroll(o,"ENROLLED");
            if(i==1)enroll(o,"DROPPED");if(i==2)enroll(o,"CANCELLED");
        }
        mvc.perform(get("/api/teacher/dashboard").param("termId",""+term).with(as(teacher)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.offeringCount").value(110)).andExpect(jsonPath("$.data.publishedCount").value(105)).andExpect(jsonPath("$.data.enrollmentCount").value(2));
        mvc.perform(get("/api/teacher/offerings").param("termId",""+term).param("status","PUBLISHED").param("page","2").param("pageSize","100").with(as(teacher)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(105)).andExpect(jsonPath("$.data.items.length()").value(5));
        mvc.perform(get("/api/teacher/enrollments").param("termId",""+term).with(as(teacher)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2)).andExpect(jsonPath("$.data.items.length()").value(2));
    }
    @Test void termsTeachersStatusesAndUnreadAreScopedToCurrentUser()throws Exception{
        long published=offering(term,teacherId,"PUBLISHED"),closed=offering(term,teacherId,"CLOSED");
        offering(term,teacherId,"DRAFT");offering(term,teacherId,"CANCELLED");
        long foreign=offering(term,otherTeacherId,"PUBLISHED"),previous=offering(anotherTerm,teacherId,"PUBLISHED");
        for(long o:List.of(published,closed,foreign,previous))enroll(o,"ENROLLED");
        for(long recipient:List.of(teacher.id(),teacher.id(),other.id()))db.insert("INSERT INTO notification(recipient_id,event_type,entity_type,entity_id,title,body) VALUES(?,'TEST','OFFERING',?,'测试','测试')",recipient,published);
        db.update("UPDATE notification SET read_at=UTC_TIMESTAMP() WHERE recipient_id=? ORDER BY id LIMIT 1",teacher.id());
        mvc.perform(get("/api/teacher/dashboard").param("termId",""+term).param("teacherId",""+otherTeacherId).with(as(teacher)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.offeringCount").value(4)).andExpect(jsonPath("$.data.publishedCount").value(1)).andExpect(jsonPath("$.data.enrollmentCount").value(2)).andExpect(jsonPath("$.data.unreadCount").value(1));
        mvc.perform(get("/api/teacher/dashboard").param("termId",""+anotherTerm).with(as(teacher))).andExpect(jsonPath("$.data.offeringCount").value(1)).andExpect(jsonPath("$.data.enrollmentCount").value(1));
        mvc.perform(get("/api/teacher/enrollments").param("termId",""+term).param("offeringId",""+foreign).with(as(teacher))).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get("/api/teacher/offerings").param("termId",""+term).param("status","PUBLISHED").param("teacherId",""+otherTeacherId).with(as(teacher))).andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].id").value(""+published));
        mvc.perform(get("/api/teacher/enrollments").with(as(teacher))).andExpect(jsonPath("$.data.total").value(3));
    }
    @Test void rosterIsPagedAndCanBeFilteredWithoutExposingCredentials()throws Exception{
        long first=offering(term,teacherId,"PUBLISHED"),second=offering(term,teacherId,"PUBLISHED");enroll(first,"ENROLLED");enroll(second,"ENROLLED");
        mvc.perform(get("/api/teacher/enrollments").param("termId",""+term).param("pageSize","1").param("page","2").with(as(teacher)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2)).andExpect(jsonPath("$.data.items.length()").value(1))
            .andExpect(jsonPath("$.data.items[0].offeringId").value(""+second)).andExpect(jsonPath("$.data.items[0].studentName").value("测试学生"))
            .andExpect(jsonPath("$.data.items[0].passwordHash").doesNotExist()).andExpect(jsonPath("$.data.items[0].userId").doesNotExist());
        mvc.perform(get("/api/teacher/enrollments").param("offeringId",""+first).with(as(teacher))).andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].offeringId").value(""+first));
        mvc.perform(get("/api/teacher/enrollments").param("page","0").with(as(teacher))).andExpect(status().isBadRequest());
    }
    @Test void emptyResultsAndRoleGuardsRemainCorrect()throws Exception{
        mvc.perform(get("/api/teacher/dashboard").param("termId",""+term).with(as(teacher))).andExpect(status().isOk()).andExpect(jsonPath("$.data.offeringCount").value(0)).andExpect(jsonPath("$.data.enrollmentCount").value(0)).andExpect(jsonPath("$.data.publishedCount").value(0));
        mvc.perform(get("/api/teacher/enrollments").with(as(teacher))).andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(0));
        for(String path:List.of("/api/teacher/dashboard","/api/teacher/enrollments")){
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).with(as(student))).andExpect(status().isForbidden());
        }
        db.update("UPDATE teacher SET enabled=FALSE WHERE id=?",teacherId);
        mvc.perform(get("/api/teacher/dashboard").with(as(teacher))).andExpect(status().isNotFound());
    }
}
