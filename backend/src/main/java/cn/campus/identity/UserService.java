package cn.campus.identity;

import cn.campus.audit.AuditService;
import cn.campus.academic.CampusStore;
import cn.campus.auth.CampusPrincipal;
import cn.campus.auth.PasswordPolicy;
import cn.campus.common.BusinessException;
import jakarta.validation.constraints.*;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {
    public enum Role { ADMIN, TEACHER, STUDENT }
    public record CreateUser(@NotBlank @Pattern(regexp="[a-zA-Z0-9_.-]{3,64}") String username,
                             @NotBlank @Size(max=72) String password, @NotNull Role role,
                             @Size(max=80) String name, @Size(max=32) String studentNo,
                             @Size(max=32) String teacherNo, @Positive Long classId) {}
    public record Page<T>(List<T> items, int page, int pageSize, long total) {}
    private final UserMapper users;
    private final ProfileMapper profiles;
    private final PasswordEncoder passwords;
    private final AuditService audit;
    private final CampusStore db;
    private final SecureRandom random = new SecureRandom();
    public UserService(UserMapper users, ProfileMapper profiles, PasswordEncoder passwords, AuditService audit, CampusStore db) {
        this.users = users; this.profiles = profiles; this.passwords = passwords; this.audit = audit; this.db=db;
    }
    public Page<UserView> list(int page, int pageSize, String query) {
        if (page < 1 || page > 1000000 || pageSize < 1 || pageSize > 100 || query.length() > 64)
            throw new BusinessException(400, "INVALID_PAGINATION", "页码须为1至1000000，每页1至100条，搜索词不超过64字");
        return new Page<>(users.list(query, pageSize, (page-1)*pageSize).stream().map(UserView::from).toList(), page, pageSize, users.count(query));
    }
    public UserView get(long id) {
        var user = users.byId(id); if (user == null) throw BusinessException.missing(); return UserView.from(user);
    }
    @Transactional
    public UserView create(CampusPrincipal actor, CreateUser request) {
        db.gate();
        PasswordPolicy.check(request.password(), request.username());
        users.lockAdmins(); requireActiveAdmin(actor);
        if (request.role() != Role.ADMIN && (request.name() == null || request.name().isBlank()))
            throw new BusinessException(400, "PROFILE_REQUIRED", "教师和学生账号必须填写姓名及对应档案");
        if (request.role() == Role.STUDENT && (request.studentNo() == null || request.studentNo().isBlank()
                || request.classId() == null || profiles.activeClass(request.classId()) != 1))
            throw new BusinessException(400, "INVALID_STUDENT_PROFILE", "请填写学号并选择有效班级");
        if (request.role() == Role.TEACHER && (request.teacherNo() == null || request.teacherNo().isBlank()))
            throw new BusinessException(400, "INVALID_TEACHER_PROFILE", "请填写教师工号");
        users.insert(request.username(), passwords.encode(request.password()), request.role().name(), true);
        var user = users.byUsername(request.username());
        if (request.role() == Role.STUDENT) profiles.student(user.id(), request.studentNo().trim(), request.name().trim(), request.classId());
        if (request.role() == Role.TEACHER) profiles.teacher(user.id(), request.teacherNo().trim(), request.name().trim());
        audit.record(actor.id(), "USER_CREATED", "USER", user.id(), null);
        return UserView.from(user);
    }
    @Transactional
    public UserView setStatus(CampusPrincipal actor, long id, boolean enabled) {
        db.gate();
        users.lockAdmins(); requireActiveAdmin(actor);
        var target = users.lock(id); if (target == null) throw BusinessException.missing();
        if (actor.id() == id && !enabled) throw BusinessException.conflict("SELF_DISABLE", "不能停用自己的账号");
        if (target.enabled() == enabled) return UserView.from(target);
        if (!enabled && target.role().equals("ADMIN") && users.enabledAdmins() <= 1)
            throw BusinessException.conflict("LAST_ADMIN", "至少保留一名启用管理员");
        users.status(id, enabled);
        if (target.role().equals("STUDENT")) db.update("UPDATE student SET enabled=?,version=version+1 WHERE user_id=?",enabled,id);
        if (target.role().equals("TEACHER")) db.update("UPDATE teacher SET enabled=?,version=version+1 WHERE user_id=?",enabled,id);
        audit.record(actor.id(), enabled ? "USER_ENABLED" : "USER_DISABLED", "USER", id, null);
        return UserView.from(users.byId(id));
    }
    @Transactional
    public String resetPassword(CampusPrincipal actor, long id) {
        db.gate();
        users.lockAdmins(); requireActiveAdmin(actor);
        var target = users.lock(id); if (target == null) throw BusinessException.missing();
        byte[] bytes = new byte[18]; random.nextBytes(bytes);
        String temporary = "Tmp1-" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        users.password(id, passwords.encode(temporary), true);
        audit.record(actor.id(), "PASSWORD_RESET", "USER", id, null);
        return temporary;
    }
    private void requireActiveAdmin(CampusPrincipal actor) {
        var current = users.byId(actor.id());
        if (current == null || !current.enabled() || !current.role().equals("ADMIN") || current.credentialVersion() != actor.credentialVersion())
            throw new BusinessException(401, "SESSION_EXPIRED", "登录已失效，请重新登录");
    }
}
