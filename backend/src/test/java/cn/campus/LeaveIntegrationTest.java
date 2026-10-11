package cn.campus;

import cn.campus.academic.*;
import cn.campus.auth.CampusPrincipal;
import cn.campus.common.BusinessException;
import cn.campus.leave.LeaveService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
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

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class LeaveIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired CampusStore db;
    @Autowired LeaveService leaves;
    @Autowired CatalogService catalog;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    CampusPrincipal admin,teacher,mentor,student,otherStudent;
    long major,schoolClass,teacherId,mentorId,studentId,term,offering,enrollment;
    Instant start,end;
    int serial;
    @BeforeEach void setup(){
        TestData.reset(jdbc);serial=0;
        admin=user("ADMIN");teacher=user("TEACHER");mentor=user("TEACHER");student=user("STUDENT");otherStudent=user("STUDENT");
        teacherId=db.insert("INSERT INTO teacher(user_id,teacher_no,name) VALUES(?,'T1','授课教师')",teacher.id());
        mentorId=db.insert("INSERT INTO teacher(user_id,teacher_no,name) VALUES(?,'T2','班级负责教师')",mentor.id());
        major=db.insert("INSERT INTO major(code,name) VALUES('M','测试专业')");
        schoolClass=db.insert("INSERT INTO school_class(code,name,major_id,entry_year,mentor_teacher_id) VALUES('C','测试班',?,2026,?)",major,mentorId);
        studentId=db.insert("INSERT INTO student(user_id,student_no,name,class_id) VALUES(?,'S1','申请学生',?)",student.id(),schoolClass);
        db.insert("INSERT INTO student(user_id,student_no,name,class_id) VALUES(?,'S2','其他学生',?)",otherStudent.id(),schoolClass);
        term=db.insert("INSERT INTO term(code,name,start_date,week_count,selection_start,selection_end,drop_end,grading_start,status) VALUES('TERM','测试学期',?,16,DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 DAY),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 2 DAY),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 3 DAY),DATE_ADD(UTC_TIMESTAMP(),INTERVAL 4 DAY),'ACTIVE')",LocalDate.now().minusDays(7));
        offering=offering(term,teacherId);enrollment=enroll(offering);
        start=Instant.now().plus(1,ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);end=start.plus(2,ChronoUnit.HOURS);
    }
    CampusPrincipal user(String role){String name="leave_"+(++serial);long id=db.insert("INSERT INTO sys_user(username,password_hash,role,must_change_password) VALUES(?,'unused-test-hash',?,FALSE)",name,role);return new CampusPrincipal(id,name,role,0);}
    long offering(long termId,long reviewer){long course=db.insert("INSERT INTO course(code,name,credits,category) VALUES(?,?,3,'ELECTIVE')","COURSE"+(++serial),"测试课程"+serial);return db.insert("INSERT INTO course_offering(code,course_id,term_id,teacher_id,capacity,credit_snapshot,category_snapshot,status) VALUES(?,?,?,?,30,3,'ELECTIVE','PUBLISHED')","O"+serial,course,termId,reviewer);}
    long enroll(long o){return db.insert("INSERT INTO enrollment(student_id,offering_id) VALUES(?,?)",studentId,o);}
    Map<String,Object> body(String kind){var b=new LinkedHashMap<String,Object>(Map.of("kind",kind,"leaveType","PERSONAL","startsAt",start.toString(),"endsAt",end.toString(),"reason","隐私事由测试"));if(kind.equals("COURSE"))b.put("offeringId",offering);else b.put("destination","隐私去向测试");return b;}
    long create(String kind){return Long.parseLong(leaves.create(student,body(kind)).get("id").toString());}
    Map<String,Object> decision(long version,String decision){return Map.of("version",version,"decision",decision,"note","已核实申请，测试审批意见");}
    void error(String code,org.assertj.core.api.ThrowableAssert.ThrowingCallable task){assertThatThrownBy(task).isInstanceOfSatisfying(BusinessException.class,e->assertThat(e.code()).isEqualTo(code));}
    long total(CampusPrincipal p){return ((Number)leaves.list(p,"","",1,20).get("total")).longValue();}
    MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder request,CampusPrincipal p){return request.with(authentication(new UsernamePasswordAuthenticationToken(p,null,List.of(new SimpleGrantedAuthority("ROLE_"+p.role())))));}
    MockHttpServletRequestBuilder request(MockHttpServletRequestBuilder r,CampusPrincipal p,Object b)throws Exception{return as(r,p).with(csrf()).contentType("application/json").content(json.writeValueAsBytes(b));}

    @Test void courseAssignmentAndOwnershipAreEnforcedOverHttp()throws Exception{
        var result=mvc.perform(request(post("/api/student/leaves"),student,body("COURSE"))).andExpect(status().isOk()).andExpect(jsonPath("$.data.reviewerId").value(""+teacherId)).andExpect(jsonPath("$.data.status").value("PENDING")).andExpect(jsonPath("$.data.actions.length()").value(1)).andReturn();
        String id=json.readTree(result.getResponse().getContentAsByteArray()).path("data").path("id").asText();
        assertThat(total(student)).isEqualTo(1);assertThat(total(teacher)).isEqualTo(1);assertThat(total(admin)).isEqualTo(1);assertThat(total(otherStudent)).isZero();assertThat(total(mentor)).isZero();
        mvc.perform(as(get("/api/student/leaves/"+id),otherStudent)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/teacher/leaves/"+id),mentor)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/admin/leaves/"+id),student)).andExpect(status().isForbidden());
        mvc.perform(request(post("/api/student/leaves/"+id+"/review"),student,decision(0,"APPROVED"))).andExpect(status().isForbidden());
        mvc.perform(request(post("/api/teacher/leaves/"+id+"/review"),mentor,decision(0,"APPROVED"))).andExpect(status().isNotFound());
    }
    @Test void campusUsesClassMentorAndKeepsOriginalAssignment(){
        long id=create("CAMPUS");assertThat(leaves.detail(student,id)).containsEntry("reviewerId",""+mentorId).containsEntry("offeringId",null);
        assertThat(total(mentor)).isEqualTo(1);assertThat(total(teacher)).isZero();
        db.update("UPDATE school_class SET mentor_teacher_id=? WHERE id=?",teacherId,schoolClass);
        assertThat(total(mentor)).isEqualTo(1);assertThat(total(teacher)).isZero();
        assertThat(leaves.review(mentor,id,decision(0,"APPROVED"))).containsEntry("status","APPROVED");
    }
    @Test void missingOrDisabledMentorBlocksCampusButNotCourse(){
        db.update("UPDATE school_class SET mentor_teacher_id=NULL WHERE id=?",schoolClass);
        assertThat(leaves.options(student)).containsEntry("campusReviewer",null);
        error("REVIEWER_NOT_CONFIGURED",()->create("CAMPUS"));
        db.update("UPDATE school_class SET mentor_teacher_id=? WHERE id=?",mentorId,schoolClass);db.update("UPDATE sys_user SET enabled=FALSE WHERE id=?",mentor.id());
        error("REVIEWER_UNAVAILABLE",()->create("CAMPUS"));assertThat(leaves.options(student)).containsEntry("campusReviewer",null);create("COURSE");
    }
    @Test void adminCanConfigureAndClearClassMentorWithVersionCheck(){
        var b=new LinkedHashMap<String,Object>(Map.of("code","C","name","测试班","majorId",major,"entryYear",2026,"version",0,"mentorTeacherId",teacherId));
        assertThat(catalog.save(admin,"classes",schoolClass,b)).containsEntry("mentorTeacherId",""+teacherId);
        error("VERSION_CONFLICT",()->catalog.save(admin,"classes",schoolClass,b));
        b.put("version",1);b.put("mentorTeacherId",studentId+100000);error("INACTIVE_REVIEWER",()->catalog.save(admin,"classes",schoolClass,b));
        b.put("mentorTeacherId",null);assertThat(catalog.save(admin,"classes",schoolClass,b)).containsEntry("mentorTeacherId",null);
    }
    @Test void approvalAndAdminSubstitutionAreAuditedAndNotifyWithoutPrivateText(){
        long id=create("CAMPUS");var result=leaves.review(admin,id,decision(0,"APPROVED"));
        assertThat(result).containsEntry("reviewedBy",""+admin.id()).containsEntry("status","APPROVED");
        assertThat(json.valueToTree(result).path("actions").size()).isEqualTo(2);
        assertThat(db.count("SELECT COUNT(*) FROM notification WHERE recipient_id=? AND event_type='LEAVE_APPROVED'",student.id())).isEqualTo(1);
        assertThat(db.count("SELECT COUNT(*) FROM notification WHERE recipient_id=?",mentor.id())).isEqualTo(2);
        assertThat(db.count("SELECT COUNT(*) FROM audit_log WHERE actor_id=? AND event_type='LEAVE_APPROVED'",admin.id())).isEqualTo(1);
        assertThat(db.rows("SELECT body FROM notification").toString()).doesNotContain("隐私事由","隐私去向","测试审批意见");
        assertThat(db.rows("SELECT * FROM audit_log").toString()).doesNotContain("隐私事由","隐私去向","测试审批意见");
    }
    @Test void reviewsRequireNoteAndCannotRepeatOrUseStaleVersion(){
        long id=create("COURSE");error("INVALID_FIELD",()->leaves.review(teacher,id,Map.of("version",0,"decision","APPROVED","note"," ")));
        leaves.review(teacher,id,decision(0,"REJECTED"));
        error("VERSION_CONFLICT",()->leaves.review(admin,id,decision(0,"APPROVED")));
        error("LEAVE_ALREADY_HANDLED",()->leaves.review(teacher,id,decision(1,"APPROVED")));
        error("LEAVE_NOT_WITHDRAWABLE",()->leaves.withdraw(student,id,Map.of("version",1)));
        assertThat(db.count("SELECT COUNT(*) FROM leave_action WHERE leave_id=?",id)).isEqualTo(2);
        create("COURSE"); // A rejected request no longer reserves the time range.
    }
    @Test void pendingAndFutureApprovedRequestsCanBeWithdrawnWithHistory(){
        long id=create("COURSE");error("NOT_FOUND",()->leaves.withdraw(otherStudent,id,Map.of("version",0)));
        assertThat(leaves.withdraw(student,id,Map.of("version",0))).containsEntry("status","WITHDRAWN");
        error("LEAVE_NOT_WITHDRAWABLE",()->leaves.withdraw(student,id,Map.of("version",1)));
        long next=create("COURSE");leaves.review(admin,next,decision(0,"APPROVED"));
        assertThat(leaves.withdraw(student,next,Map.of("version",1))).containsEntry("status","WITHDRAWN").containsEntry("reviewedBy",""+admin.id());
        assertThat(db.count("SELECT COUNT(*) FROM leave_action WHERE leave_id=?",next)).isEqualTo(3);
        assertThat(db.count("SELECT COUNT(*) FROM notification WHERE recipient_id=? AND event_type='LEAVE_WITHDRAWN'",admin.id())).isEqualTo(1);
    }
    @Test void startedApprovedLeaveCannotBeWithdrawnAndExpiredCannotBeApproved(){
        long id=create("COURSE");leaves.review(teacher,id,decision(0,"APPROVED"));
        db.update("UPDATE leave_request SET starts_at=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 HOUR) WHERE id=?",id);
        error("LEAVE_NOT_WITHDRAWABLE",()->leaves.withdraw(student,id,Map.of("version",1)));
        db.update("UPDATE leave_request SET status='PENDING',ends_at=DATE_SUB(UTC_TIMESTAMP(),INTERVAL 1 MINUTE) WHERE id=?",id);
        error("LEAVE_EXPIRED",()->leaves.review(admin,id,decision(1,"APPROVED")));
        leaves.review(admin,id,decision(1,"REJECTED"));
    }
    @Test void invalidTimesAndUnexpectedFieldsFailBeforeAnyWrite()throws Exception{
        var b=body("COURSE");b.put("startsAt",Instant.now().minusSeconds(60).toString());error("INVALID_LEAVE_DATES",()->leaves.create(student,b));
        b.put("startsAt",end.toString());error("INVALID_LEAVE_DATES",()->leaves.create(student,b));
        b.put("startsAt",start.toString());b.put("endsAt",start.plus(31,ChronoUnit.DAYS).toString());error("LEAVE_TOO_LONG",()->leaves.create(student,b));
        b.put("endsAt",end.toString());b.put("startsAt","2026-10-20T10:00:00");error("INVALID_DATE",()->leaves.create(student,b));
        b.put("startsAt",start.plus(200,ChronoUnit.DAYS).toString());b.put("endsAt",end.plus(200,ChronoUnit.DAYS).toString());error("OUTSIDE_TERM",()->leaves.create(student,b));
        b.put("reviewerId",mentorId);mvc.perform(request(post("/api/student/leaves"),student,b)).andExpect(status().isBadRequest());
        assertThat(db.count("SELECT COUNT(*) FROM leave_request")).isZero();assertThat(db.count("SELECT COUNT(*) FROM notification")).isZero();
    }
    @Test void wrongKindFieldsAndBlankOrOversizedReasonAreRejected(){
        var b=body("CAMPUS");b.put("offeringId",offering);error("INVALID_FIELD",()->leaves.create(student,b));b.remove("offeringId");b.put("destination"," ");error("INVALID_FIELD",()->leaves.create(student,b));
        var c=body("COURSE");c.put("destination","无须去向");error("INVALID_FIELD",()->leaves.create(student,c));c.remove("destination");c.put("reason","x".repeat(1001));error("INVALID_FIELD",()->leaves.create(student,c));c.put("reason"," ");error("INVALID_FIELD",()->leaves.create(student,c));
    }
    @Test void onlyOwnActiveUnfinishedCourseCanBeSelectedAndApproved(){
        error("COURSE_NOT_ELIGIBLE",()->leaves.create(otherStudent,body("COURSE")));
        long id=create("COURSE");db.update("UPDATE enrollment SET status='DROPPED' WHERE id=?",enrollment);error("COURSE_NOT_ELIGIBLE",()->leaves.review(teacher,id,decision(0,"APPROVED")));
        db.update("UPDATE enrollment SET status='ENROLLED' WHERE id=?",enrollment);db.insert("INSERT INTO grade(enrollment_id,score,published_at,updated_by) VALUES(?,80,UTC_TIMESTAMP(),?)",enrollment,teacher.id());
        error("COURSE_NOT_ELIGIBLE",()->leaves.review(teacher,id,decision(0,"APPROVED")));assertThat(json.valueToTree(leaves.options(student)).path("courses")).isEmpty();
        db.update("DELETE FROM grade WHERE enrollment_id=?",enrollment);db.update("UPDATE term SET status='ARCHIVED' WHERE id=?",term);
        error("COURSE_NOT_ELIGIBLE",()->create("COURSE"));error("COURSE_NOT_ELIGIBLE",()->leaves.review(admin,id,decision(0,"APPROVED")));
    }
    @Test void sameCourseAndCampusOverlapsAreBlockedButAdjacentOrDifferentCoursesAllowed(){
        long id=create("COURSE");error("LEAVE_OVERLAP",()->create("COURSE"));error("LEAVE_OVERLAP",()->create("CAMPUS"));
        long second=offering(term,teacherId);enroll(second);var b=body("COURSE");b.put("offeringId",second);leaves.create(student,b);
        var adjacent=body("COURSE");adjacent.put("startsAt",end.toString());adjacent.put("endsAt",end.plusSeconds(60).toString());leaves.create(student,adjacent);
        leaves.withdraw(student,id,Map.of("version",0));create("COURSE");
    }
    @Test void campusRequestAlsoBlocksOverlappingCourseRequest(){create("CAMPUS");error("LEAVE_OVERLAP",()->create("COURSE"));error("LEAVE_OVERLAP",()->create("CAMPUS"));}
    @Test void twoConcurrentSubmissionsHaveOneRequestAndOneNotification()throws Exception{
        var result=race(()->attempt(()->create("COURSE")),()->attempt(()->create("COURSE")));
        assertThat(result).containsExactlyInAnyOrder("OK","LEAVE_OVERLAP");assertThat(db.count("SELECT COUNT(*) FROM leave_request")).isEqualTo(1);assertThat(db.count("SELECT COUNT(*) FROM notification")).isEqualTo(1);
    }
    @Test void teacherAndAdminConcurrentDecisionsCommitOnlyOnce()throws Exception{
        long id=create("COURSE");var result=race(()->attempt(()->leaves.review(teacher,id,decision(0,"APPROVED"))),()->attempt(()->leaves.review(admin,id,decision(0,"REJECTED"))));
        assertThat(result).containsExactlyInAnyOrder("OK","VERSION_CONFLICT");assertThat(db.count("SELECT COUNT(*) FROM leave_action WHERE leave_id=?",id)).isEqualTo(2);assertThat(db.count("SELECT COUNT(*) FROM notification WHERE recipient_id=?",student.id())).isEqualTo(1);
    }
    @SafeVarargs final List<String> race(Supplier<String>...tasks)throws Exception{var barrier=new CyclicBarrier(tasks.length);try(var pool=Executors.newFixedThreadPool(tasks.length)){var futures=Arrays.stream(tasks).map(t->pool.submit(()->{barrier.await(10,TimeUnit.SECONDS);return t.get();})).toList();List<String> result=new ArrayList<>();for(var f:futures)result.add(f.get(30,TimeUnit.SECONDS));return result;}}
    String attempt(Runnable action){try{action.run();return "OK";}catch(BusinessException e){return e.code();}}
    @Test void filtersRolesAndCsrfAreEnforced()throws Exception{
        long id=create("COURSE");
        mvc.perform(as(post("/api/student/leaves"),student).contentType("application/json").content(json.writeValueAsBytes(body("CAMPUS")))).andExpect(status().isForbidden());
        mvc.perform(request(post("/api/admin/leaves"),admin,body("CAMPUS"))).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/admin/leaves").param("status","APPROVED"),admin)).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(as(get("/api/admin/leaves").param("status","BOGUS"),admin)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/teacher/leaves").param("pageSize","101"),teacher)).andExpect(status().isBadRequest());
        db.update("UPDATE sys_user SET credential_version=credential_version+1 WHERE id=?",teacher.id());error("SESSION_EXPIRED",()->leaves.review(teacher,id,decision(0,"APPROVED")));
    }
    @Test void dashboardLinksUseSameEnabledAndEnrollmentScope()throws Exception{
        db.update("UPDATE student SET enabled=FALSE WHERE user_id=?",otherStudent.id());db.update("UPDATE teacher SET enabled=FALSE WHERE id=?",mentorId);
        db.insert("INSERT INTO school_class(code,name,major_id,entry_year,enabled) VALUES('DISABLED','停用班级',?,2026,FALSE)",major);
        long dropped=offering(term,teacherId),cancelled=offering(term,teacherId);enroll(dropped);enroll(cancelled);
        db.update("UPDATE enrollment SET status='DROPPED' WHERE offering_id=?",dropped);db.update("UPDATE enrollment SET status='CANCELLED' WHERE offering_id=?",cancelled);
        mvc.perform(as(get("/api/admin/dashboard").param("termId",""+term),admin)).andExpect(status().isOk()).andExpect(jsonPath("$.data.studentCount").value(1)).andExpect(jsonPath("$.data.teacherCount").value(1)).andExpect(jsonPath("$.data.classCount").value(1)).andExpect(jsonPath("$.data.enrollmentCount").value(1));
        for(String resource:List.of("students","teachers","classes"))mvc.perform(as(get("/api/admin/"+resource).param("enabled","true"),admin)).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(as(get("/api/admin/enrollments").param("termId",""+term),admin)).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].studentName").value("申请学生"));
        mvc.perform(as(get("/api/admin/enrollments").param("termId","999999"),admin)).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(as(get("/api/admin/enrollments"),teacher)).andExpect(status().isForbidden());
    }
}
