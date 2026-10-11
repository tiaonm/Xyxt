package cn.campus.auth;

import cn.campus.audit.AuditService;
import cn.campus.common.BusinessException;
import cn.campus.identity.UserMapper;
import cn.campus.identity.UserRecord;
import java.nio.charset.StandardCharsets;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    private final UserMapper users;
    private final PasswordEncoder passwords;
    private final AuditService audit;
    private final String dummyHash;
    public AuthService(UserMapper users, PasswordEncoder passwords, AuditService audit) {
        this.users = users; this.passwords = passwords; this.audit = audit;
        this.dummyHash = passwords.encode("dummy-authentication-value");
    }
    public UserRecord verify(String username, String password) {
        var user = users.byUsername(username);
        boolean valid = matches(password, user == null ? dummyHash : user.passwordHash());
        if (!valid || user == null || !user.enabled()) throw new BusinessException(401, "INVALID_CREDENTIALS", "账号或密码不正确");
        return user;
    }
    @Transactional
    public void changePassword(CampusPrincipal principal, String oldPassword, String newPassword) {
        var user = users.lock(principal.id());
        if (user == null || !user.enabled() || user.credentialVersion() != principal.credentialVersion())
            throw new BusinessException(401, "SESSION_EXPIRED", "登录已失效，请重新登录");
        PasswordPolicy.check(newPassword, user.username());
        if (!matches(oldPassword, user.passwordHash())) throw new BusinessException(400, "INVALID_OLD_PASSWORD", "原密码不正确");
        if (passwords.matches(newPassword, user.passwordHash())) throw new BusinessException(400, "PASSWORD_UNCHANGED", "新密码不能与原密码相同");
        users.password(user.id(), passwords.encode(newPassword), false);
        audit.record(user.id(), "PASSWORD_CHANGED", "USER", user.id(), null);
    }
    private boolean matches(String plaintext, String hash) {
        return plaintext.getBytes(StandardCharsets.UTF_8).length <= 72 && passwords.matches(plaintext, hash);
    }
}
