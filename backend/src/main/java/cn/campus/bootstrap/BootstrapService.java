package cn.campus.bootstrap;

import cn.campus.auth.PasswordPolicy;
import cn.campus.identity.UserMapper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BootstrapService {
    private final UserMapper users;
    private final PasswordEncoder passwords;
    public BootstrapService(UserMapper users, PasswordEncoder passwords) { this.users = users; this.passwords = passwords; }
    @Transactional
    public void initialize(String username, String password) {
        if (users.countAll() != 0) return;
        if (password.isBlank()) throw new IllegalStateException("Empty database requires BOOTSTRAP_PASSWORD");
        if (!username.matches("[a-zA-Z0-9_.-]{3,64}")) throw new IllegalStateException("Invalid BOOTSTRAP_USERNAME");
        PasswordPolicy.check(password, username);
        users.insert(username, passwords.encode(password), "ADMIN", true);
    }
}
