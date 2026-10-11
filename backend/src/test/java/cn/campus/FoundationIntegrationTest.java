package cn.campus;

import cn.campus.bootstrap.BootstrapService;
import cn.campus.auth.CampusPrincipal;
import cn.campus.common.BusinessException;
import cn.campus.identity.UserMapper;
import cn.campus.identity.UserService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FoundationIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserMapper users;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper json;
    @Autowired Flyway flyway;
    @Autowired BootstrapService bootstrap;
    @Autowired UserService userService;
    static final String PASSWORD = "CampusTest2026!";
    static String hash;
    static AtomicInteger remote = new AtomicInteger();
    String adminName, studentName, teacherName;
    long adminId, studentId, teacherId, classId;

    @BeforeEach void prepare() {
        // Fail closed: fixture cleanup is restricted to the isolated test schema and account.
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("campus_test");
        assertThat(jdbc.queryForObject("SELECT CURRENT_USER()", String.class)).startsWith("campus_test@");
        TestData.reset(jdbc);
        if (hash == null) hash = passwords.encode(PASSWORD);
        String suffix = UUID.randomUUID().toString().substring(0,8);
        adminName = "admin_" + suffix; studentName = "student_" + suffix; teacherName = "teacher_" + suffix;
        users.insert(adminName,hash,"ADMIN",false); adminId = users.byUsername(adminName).id();
        users.insert(studentName,hash,"STUDENT",false); studentId = users.byUsername(studentName).id();
        users.insert(teacherName,hash,"TEACHER",false); teacherId = users.byUsername(teacherName).id();
        jdbc.update("INSERT INTO major(code,name) VALUES('TEST-M','测试专业')");
        long majorId = jdbc.queryForObject("SELECT id FROM major WHERE code='TEST-M'",Long.class);
        jdbc.update("INSERT INTO school_class(code,name,major_id,entry_year) VALUES('TEST-C','测试班级',?,2026)",majorId);
        classId = jdbc.queryForObject("SELECT id FROM school_class WHERE code='TEST-C'",Long.class);
        jdbc.update("INSERT INTO student(user_id,student_no,name,class_id) VALUES(?,'TEST-S','测试学生',?)",studentId,classId);
        jdbc.update("INSERT INTO teacher(user_id,teacher_no,name) VALUES(?,'TEST-T','测试教师')",teacherId);
    }
    record Browser(MockHttpSession session, String token) {}
    Browser csrf(MockHttpSession session) throws Exception {
        var request = get("/api/auth/csrf"); if (session != null) request.session(session);
        var result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        return new Browser((MockHttpSession)result.getRequest().getSession(),tree(result).at("/data/token").asText());
    }
    Browser login(String username) throws Exception {
        Browser guest = csrf(null);
        mvc.perform(write(post("/api/auth/login"),guest,Map.of("username",username,"password",PASSWORD)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").isString());
        return csrf(guest.session());
    }
    MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder request, Browser browser, Object body) throws Exception {
        return request.session(browser.session()).header("X-CSRF-TOKEN",browser.token()).contentType("application/json")
            .content(json.writeValueAsBytes(body)).with(r -> { r.setRemoteAddr("192.0.2." + (remote.incrementAndGet()%250+1)); return r; });
    }
    JsonNode tree(MvcResult result) throws Exception { return json.readTree(result.getResponse().getContentAsByteArray()); }

    @Test void migrationCreates26BusinessTablesAndCanRunAgain() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name NOT IN ('flyway_schema_history','academic_write_lock','auth_login_guard')",Long.class)).isEqualTo(26L);
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(flyway.info().pending()).isEmpty();
    }
    @Test void anonymousAccessIsRejectedWithStructuredError() throws Exception {
        mvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
            .andExpect(jsonPath("$.requestId").isString()).andExpect(header().exists("X-Request-Id"));
    }
    @Test void loginRotatesSessionAndCsrfAndDoesNotExposeSecrets() throws Exception {
        var guest = csrf(null); String oldId = guest.session().getId();
        var result = mvc.perform(write(post("/api/auth/login"),guest,Map.of("username",adminName,"password",PASSWORD)))
            .andExpect(status().isOk()).andReturn();
        assertThat(guest.session().getId()).isNotEqualTo(oldId);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("passwordHash",hash,PASSWORD);
        var loggedIn = csrf(guest.session()); assertThat(loggedIn.token()).isNotEqualTo(guest.token());
        mvc.perform(get("/api/auth/me").session(loggedIn.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.role").value("ADMIN"));
    }
    @Test void unknownWrongAndDisabledLoginHaveSameError() throws Exception {
        var guest = csrf(null);
        for (String username : List.of(adminName,"missing_" + adminName)) {
            mvc.perform(write(post("/api/auth/login"),guest,Map.of("username",username,"password","WrongPassword1")))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
        users.status(studentId,false);
        mvc.perform(write(post("/api/auth/login"),guest,Map.of("username",studentName,"password",PASSWORD)))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }
    @Test void csrfIsRequiredEvenForLogin() throws Exception {
        mvc.perform(post("/api/auth/login").contentType("application/json").content(json.writeValueAsBytes(Map.of("username",adminName,"password",PASSWORD))))
            .andExpect(status().isForbidden());
        var browser = login(adminName);
        mvc.perform(put("/api/admin/users/"+studentId+"/status").session(browser.session()).header("X-CSRF-TOKEN","forged").contentType("application/json").content("{\"enabled\":false}"))
            .andExpect(status().isForbidden());
        assertThat(users.byId(studentId).enabled()).isTrue();
    }
    @Test void roleBoundariesRejectDirectRequests() throws Exception {
        var student = login(studentName); var teacher = login(teacherName);
        mvc.perform(get("/api/admin/users").session(student.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/users").session(teacher.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/teacher/offerings").session(student.session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/student/grades").session(teacher.session())).andExpect(status().isForbidden());
    }
    @Test void currentProfileCannotBeRedirectedToAnotherUser() throws Exception {
        var student = login(studentName);
        mvc.perform(get("/api/me/profile").param("userId",String.valueOf(adminId)).session(student.session()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.userId").value(String.valueOf(studentId)))
            .andExpect(jsonPath("$.data.name").value("测试学生"));
    }
    @Test void disablingUserRevokesSessionAndIsIdempotent() throws Exception {
        var student = login(studentName); var admin = login(adminName);
        for (int i=0;i<2;i++) mvc.perform(write(put("/api/admin/users/"+studentId+"/status"),admin,Map.of("enabled",false))).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").session(student.session())).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE event_type='USER_DISABLED'",Long.class)).isEqualTo(1L);
    }
    @Test void resetRevokesOldSessionAndRequiresPasswordChange() throws Exception {
        var student = login(studentName); var admin = login(adminName);
        var result = mvc.perform(write(post("/api/admin/users/"+studentId+"/reset-password"),admin,Map.of())).andExpect(status().isOk()).andReturn();
        String temporary = tree(result).at("/data/temporaryPassword").asText();
        assertThat(passwords.matches(temporary,users.byId(studentId).passwordHash())).isTrue();
        mvc.perform(get("/api/auth/me").session(student.session())).andExpect(status().isUnauthorized());
        var guest = csrf(null);
        mvc.perform(write(post("/api/auth/login"),guest,Map.of("username",studentName,"password",temporary))).andExpect(status().isOk());
        mvc.perform(get("/api/me/profile").session(guest.session())).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
        mvc.perform(get("/api/auth/me").session(guest.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.mustChangePassword").value(true));
        var browser = csrf(guest.session());
        mvc.perform(write(put("/api/auth/password"),browser,Map.of("oldPassword",temporary,"newPassword","ChangedPassword2026!"))).andExpect(status().isOk());
        assertThat(users.byId(studentId).mustChangePassword()).isFalse();
        assertThat(browser.session().isInvalid()).isTrue();
    }
    @Test void wrongOldPasswordAndWeakNewPasswordAreRejected() throws Exception {
        var browser = login(studentName);
        mvc.perform(write(put("/api/auth/password"),browser,Map.of("oldPassword","wrong-password","newPassword","NewPassword2026!")))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_OLD_PASSWORD"));
        mvc.perform(write(put("/api/auth/password"),browser,Map.of("oldPassword",PASSWORD,"newPassword","123")))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
        assertThat(users.byId(studentId).passwordHash()).isEqualTo(hash);
    }
    @Test void passwordChangeInvalidatesOtherSessions() throws Exception {
        var first = login(studentName); var second = login(studentName);
        mvc.perform(write(put("/api/auth/password"),first,Map.of("oldPassword",PASSWORD,"newPassword","SecondPassword2026!"))).andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").session(second.session())).andExpect(status().isUnauthorized());
    }
    @Test void logoutRemovesSession() throws Exception {
        var browser = login(studentName);
        mvc.perform(write(post("/api/auth/logout"),browser,Map.of())).andExpect(status().isOk());
        assertThat(browser.session().isInvalid()).isTrue();
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }
    @Test void createStudentLinksAccountAndProfile() throws Exception {
        var admin = login(adminName);
        var result = mvc.perform(write(post("/api/admin/users"),admin,Map.of("username","new_student","password",PASSWORD,"role","STUDENT","name","新增学生","studentNo","NEW-S","classId",String.valueOf(classId))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.mustChangePassword").value(true)).andReturn();
        String id = tree(result).at("/data/id").asText();
        assertThat(jdbc.queryForObject("SELECT name FROM student WHERE user_id=?",String.class,id)).isEqualTo("新增学生");
        assertThat(users.byUsername("new_student").passwordHash()).isNotEqualTo(PASSWORD);
    }
    @Test void duplicateStudentRollsBackNewAccountAndAudit() throws Exception {
        var admin = login(adminName); long before = users.countAll();
        mvc.perform(write(post("/api/admin/users"),admin,Map.of("username","rolled_back_student","password",PASSWORD,"role","STUDENT","name","重复学生","studentNo","TEST-S","classId",String.valueOf(classId))))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DATA_CONFLICT"));
        assertThat(users.countAll()).isEqualTo(before);
        assertThat(users.byUsername("rolled_back_student")).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log",Long.class)).isZero();
    }
    @Test void missingProfileAndInvalidClassDoNotCreateAccounts() throws Exception {
        var admin = login(adminName);
        mvc.perform(write(post("/api/admin/users"),admin,Map.of("username","invalid_student","password",PASSWORD,"role","STUDENT"))).andExpect(status().isBadRequest());
        mvc.perform(write(post("/api/admin/users"),admin,Map.of("username","invalid_student","password",PASSWORD,"role","STUDENT","name","学生","studentNo","NEW","classId","999999999"))).andExpect(status().isBadRequest());
        assertThat(users.byUsername("invalid_student")).isNull();
    }
    @Test void validationRejectsUnknownFieldsAndInvalidRole() throws Exception {
        var guest = csrf(null);
        mvc.perform(write(post("/api/auth/login"),guest,Map.of("username",adminName,"password",PASSWORD,"role","ADMIN")))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        var admin = login(adminName);
        mvc.perform(write(post("/api/admin/users"),admin,Map.of("username","invalid_role","password",PASSWORD,"role","ROOT"))).andExpect(status().isBadRequest());
    }
    @Test void adminCannotDisableSelfAndResponsesNeverIncludeHashes() throws Exception {
        var admin = login(adminName);
        mvc.perform(write(put("/api/admin/users/"+adminId+"/status"),admin,Map.of("enabled",false)))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SELF_DISABLE"));
        var result = mvc.perform(get("/api/admin/users").session(admin.session())).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("passwordHash",hash,PASSWORD);
        assertThat(tree(result).at("/data/total").asLong()).isEqualTo(3);
    }
    @Test void pagingAndQueryAreBoundedAndParameterized() throws Exception {
        var admin = login(adminName);
        mvc.perform(get("/api/admin/users").param("pageSize","101").session(admin.session())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/users").param("page","0").session(admin.session())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/users").param("query","' OR 1=1 --").session(admin.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));
    }
    @Test void bootstrapDoesNotOverwriteExistingUserOrAddAnotherAdmin() {
        bootstrap.initialize("another_admin","AnotherPassword2026!");
        assertThat(users.countAll()).isEqualTo(3);
        assertThat(users.byId(adminId).passwordHash()).isEqualTo(hash);
    }
    @Test void databaseRejectsInvalidRoleAndOrphanProfile() {
        assertThatThrownBy(() -> jdbc.update("INSERT INTO sys_user(username,password_hash,role) VALUES('bad_role','x','ROOT')"))
            .isInstanceOf(org.springframework.dao.DataAccessException.class)
            .satisfies(ex -> assertThat(((java.sql.SQLException)ex.getCause()).getErrorCode()).isEqualTo(3819));
        assertThatThrownBy(() -> jdbc.update("INSERT INTO student(user_id,student_no,name,class_id) VALUES(999999999,'ORPHAN','无效',?)",classId))
            .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
    @Test void oversizedUtf8PasswordIsRejectedWithoutServerError() throws Exception {
        var guest = csrf(null);
        mvc.perform(write(post("/api/auth/login"),guest,Map.of("username",adminName,"password","密".repeat(30))))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }
    @Test void concurrentAdminDisableCannotRemoveAllAdministrators() throws Exception {
        users.insert("second_admin",hash,"ADMIN",false);
        var first=CampusPrincipal.from(users.byId(adminId));
        var second=CampusPrincipal.from(users.byUsername("second_admin"));
        var ready=new CountDownLatch(2); var start=new CountDownLatch(1);
        try (var executor=Executors.newFixedThreadPool(2)) {
            var one=executor.submit(() -> { ready.countDown(); start.await(); return disable(first,second.id()); });
            var two=executor.submit(() -> { ready.countDown(); start.await(); return disable(second,first.id()); });
            assertThat(ready.await(5,TimeUnit.SECONDS)).isTrue(); start.countDown();
            assertThat(List.of(one.get(10,TimeUnit.SECONDS),two.get(10,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
            assertThat(users.enabledAdmins()).isEqualTo(1);
        }
    }
    private boolean disable(CampusPrincipal actor,long target) {
        try { userService.setStatus(actor,target,false); return true; }
        catch (BusinessException ex) { assertThat(ex.code()).isEqualTo("SESSION_EXPIRED"); return false; }
    }
}
