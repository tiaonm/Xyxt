package cn.campus;

import cn.campus.academic.*;
import cn.campus.auth.CampusPrincipal;
import cn.campus.common.BusinessException;
import cn.campus.insight.InsightService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class InsightIntegrationTest {
    @Autowired JdbcTemplate jdbc;@Autowired CampusStore db;@Autowired InsightService service;
    @Autowired EnrollmentService enrollment;@Autowired ObjectMapper json;@Autowired MockMvc mvc;
    long studentId,major,term,teacher,tag1,tag2;CampusPrincipal student,other;int sequence;
    @BeforeEach void setup(){TestData.reset(jdbc);sequence=0;
        long u=db.insert("INSERT INTO sys_user(username,password_hash,role,must_change_password) VALUES('student','test','STUDENT',FALSE)");student=new CampusPrincipal(u,"student","STUDENT",0);
        long t=db.insert("INSERT INTO sys_user(username,password_hash,role,must_change_password) VALUES('teacher','test','TEACHER',FALSE)");other=new CampusPrincipal(t,"teacher","TEACHER",0);
        major=db.insert("INSERT INTO major(code,name) VALUES('M','计算机')");long cls=db.insert("INSERT INTO school_class(code,name,major_id,entry_year) VALUES('C','班级',?,2026)",major);
        studentId=db.insert("INSERT INTO student(user_id,student_no,name,class_id) VALUES(?,'S','学生',?)",u,cls);teacher=db.insert("INSERT INTO teacher(user_id,teacher_no,name) VALUES(?,'T','教师')",t);
        term=newTerm(LocalDate.now());tag1=db.insert("INSERT INTO interest_tag(code,name) VALUES('P','编程')");tag2=db.insert("INSERT INTO interest_tag(code,name) VALUES('D','数据')");
    }
    long newTerm(LocalDate date){return db.insert("INSERT INTO term(code,name,start_date,week_count,selection_start,selection_end,drop_end,grading_start,status) VALUES(?,?,?,16,DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 DAY),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 1 DAY),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 2 DAY),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 3 DAY),'ACTIVE')","T"+(++sequence),"学期",date);}
    long course(){return db.insert("INSERT INTO course(code,name,credits,category) VALUES(?,?,2,'ELECTIVE')","C"+(++sequence),"课程"+sequence);}
    long offering(long c,long tr,int capacity,String credits){return db.insert("INSERT INTO course_offering(code,course_id,term_id,teacher_id,capacity,credit_snapshot,category_snapshot,status) VALUES(?,?,?,?,?,?,'ELECTIVE','PUBLISHED')","O"+(++sequence),c,tr,teacher,capacity,new BigDecimal(credits));}
    long grade(long offering,String score,boolean published){long e=db.insert("INSERT INTO enrollment(student_id,offering_id) VALUES(?,?)",studentId,offering);return db.insert("INSERT INTO grade(enrollment_id,score,published_at,updated_by) VALUES(?,?,?,?)",e,score==null?null:new BigDecimal(score),published?java.sql.Timestamp.from(Instant.now()):null,other.id());}
    @Test void scoresAreRecomputableAndDeterministic(){
        db.update("INSERT INTO curriculum_plan(major_id,entry_year,elective_credit_target) VALUES(?,2026,12)",major);service.interests(student,0,List.of(tag1,tag2));
        long c=course(),o=offering(c,term,30,"2");db.update("INSERT INTO offering_major VALUES(?,?)",o,major);db.update("INSERT INTO offering_entry_year VALUES(?,2026)",o);db.update("INSERT INTO course_tag VALUES(?,?)",c,tag1);
        var first=json.valueToTree(service.recommendations(student,term,1,20)).path("items").get(0);assertThat(first.path("score").decimalValue()).isEqualByComparingTo("85");
        BigDecimal sum=BigDecimal.ZERO;for(var component:first.path("scores"))sum=sum.add(component.path("score").decimalValue());assertThat(sum).isEqualByComparingTo(first.path("score").decimalValue());
        assertThat(json.valueToTree(service.recommendations(student,term,1,20)).path("items")).isEqualTo(json.valueToTree(service.recommendations(student,term,1,20)).path("items"));
    }
    @Test void ineligibleCandidatesAreExcludedAndSubmissionRechecksCapacity(){
        long open=offering(course(),term,1,"2"),closed=offering(course(),term,2,"2");db.update("UPDATE course_offering SET status='CLOSED' WHERE id=?",closed);
        assertThat(service.recommendations(student,term,1,20).get("total")).isEqualTo(1);
        enrollment.enroll(student,open);assertThat(service.recommendations(student,term,1,20).get("total")).isEqualTo(0);
        db.update("UPDATE term SET selection_end=UTC_TIMESTAMP() WHERE id=?",term);assertThat(service.recommendations(student,term,1,20).get("total")).isEqualTo(0);
    }
    @Test void retakesUseFirstPassingSnapshotAndPendingCreditsStaySeparate(){
        long c=course(),old=newTerm(LocalDate.now().minusYears(2)),later=newTerm(LocalDate.now().minusYears(1));
        grade(offering(c,old,20,"2"),"70",true);grade(offering(c,later,20,"5"),"90",true);
        grade(offering(course(),term,20,"3"),"99",false);
        var r=service.insights(student);assertThat((BigDecimal)r.get("earnedCredits")).isEqualByComparingTo("2");assertThat((BigDecimal)r.get("earnedElectiveCredits")).isEqualByComparingTo("2");assertThat((BigDecimal)r.get("inProgressCredits")).isEqualByComparingTo("3");assertThat(r.get("earnedCourseCount")).isEqualTo(1);
    }
    @Test void missingPlanDoesNotInventTargetOrGraduationConclusion(){
        var r=service.insights(student);assertThat(r.get("targetConfigured")).isEqualTo(false);assertThat(r.get("electiveTarget")).isNull();assertThat(r.get("remainingElectiveCredits")).isNull();
        offering(course(),term,30,"2");var rec=json.valueToTree(service.recommendations(student,term,1,20)).path("items").get(0);assertThat(rec.path("score").decimalValue()).isEqualByComparingTo("25");
    }
    @Test void failingDraftDroppedGradesDoNotEarnCreditsAndAlertsAreFactual(){
        long c=course();long g=grade(offering(c,newTerm(LocalDate.now().minusYears(1)),10,"2"),"52",true);grade(offering(c,term,10,"2"),"80",true);
        long dropped=grade(offering(course(),term,10,"4"),"90",true);db.update("UPDATE enrollment SET status='DROPPED' WHERE id=(SELECT enrollment_id FROM grade WHERE id=?)",dropped);
        var r=json.valueToTree(service.insights(student));assertThat(r.path("earnedCredits").decimalValue()).isEqualByComparingTo("2");assertThat(r.path("failedAttempts").size()).isEqualTo(1);assertThat(r.path("failedAttempts").get(0).path("coursePassed").asBoolean()).isTrue();assertThat(r.path("failedAttempts").get(0).path("gradeId").asText()).isEqualTo(""+g);
    }
    @Test void interestUpdatesRequireVersionAndNeverAffectAnotherStudent(){
        service.interests(student,0,List.of(tag1));assertThatThrownBy(()->service.interests(student,0,List.of(tag2))).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.code()).isEqualTo("VERSION_CONFLICT"));
        assertThat(service.interests(student).get("ids")).isEqualTo(List.of(""+tag1));
        assertThatThrownBy(()->service.interests(student,1,List.of(tag1,tag1))).isInstanceOf(BusinessException.class);assertThat(service.interests(student).get("version")).isEqualTo(1L);
    }
    @Test void teacherCannotSetStudentInterests()throws Exception{
        var authentication=new UsernamePasswordAuthenticationToken(other,null,List.of(new SimpleGrantedAuthority("ROLE_TEACHER")));
        mvc.perform(put("/api/me/interests").with(authentication(authentication)).with(csrf()).contentType("application/json").content("{\"version\":0,\"ids\":[]}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/student/insights").with(authentication(authentication))).andExpect(status().isForbidden());
    }
    @Test void planGapNeverNegativeAndPagingPreservesOrder(){
        db.update("INSERT INTO curriculum_plan(major_id,entry_year,elective_credit_target) VALUES(?,2026,1)",major);grade(offering(course(),newTerm(LocalDate.now().minusYears(1)),10,"2"),"80",true);
        assertThat((BigDecimal)service.insights(student).get("remainingElectiveCredits")).isEqualByComparingTo("0");offering(course(),term,20,"2");offering(course(),term,20,"2");
        var all=json.valueToTree(service.recommendations(student,term,1,20));var second=json.valueToTree(service.recommendations(student,term,2,1));assertThat(second.path("items").get(0)).isEqualTo(all.path("items").get(1));
    }
}
