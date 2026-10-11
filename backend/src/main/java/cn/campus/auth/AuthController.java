package cn.campus.auth;

import cn.campus.common.ApiResponse;
import cn.campus.identity.UserMapper;
import cn.campus.identity.UserView;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.Map;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;
    private final UserMapper users;
    private final LoginLimiter limiter;
    private final SecurityContextRepository contexts;
    private final CsrfTokenRepository tokens;
    public AuthController(AuthService auth, UserMapper users, LoginLimiter limiter, SecurityContextRepository contexts, CsrfTokenRepository tokens) {
        this.auth = auth; this.users = users; this.limiter = limiter; this.contexts = contexts; this.tokens = tokens;
    }
    public record Login(@NotBlank @Pattern(regexp="[a-zA-Z0-9_.-]{3,64}") String username, @NotBlank @Size(max=72) String password) {}
    public record PasswordChange(@NotBlank @Size(max=72) String oldPassword, @NotBlank @Size(max=72) String newPassword) {}
    @GetMapping("/csrf") ApiResponse<?> csrf(CsrfToken token) {
        return ApiResponse.of(Map.of("token", token.getToken(), "headerName", token.getHeaderName()));
    }
    @PostMapping("/login") ApiResponse<UserView> login(@Valid @RequestBody Login body, HttpServletRequest req, HttpServletResponse res) {
        var user = limiter.attempt(body.username(), req.getRemoteAddr(), () -> auth.verify(body.username(), body.password()));
        req.getSession(true); req.changeSessionId();
        var authentication = UsernamePasswordAuthenticationToken.authenticated(CampusPrincipal.from(user), null,
            List.of(new SimpleGrantedAuthority("ROLE_" + user.role())));
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication); SecurityContextHolder.setContext(context);
        contexts.saveContext(context, req, res);
        tokens.saveToken(null, req, res);
        return ApiResponse.of(UserView.from(user));
    }
    @GetMapping("/me") ApiResponse<UserView> me(@AuthenticationPrincipal CampusPrincipal p) {
        return ApiResponse.of(UserView.from(users.sessionState(p.id())));
    }
    @PutMapping("/password") ApiResponse<?> password(@AuthenticationPrincipal CampusPrincipal p, @Valid @RequestBody PasswordChange body,
                                                    HttpServletRequest req, HttpServletResponse res) {
        auth.changePassword(p, body.oldPassword(), body.newPassword());
        logoutSession(req, res);
        return ApiResponse.of(Map.of("message", "密码已修改，请重新登录"));
    }
    @PostMapping("/logout") ApiResponse<?> logout(HttpServletRequest req, HttpServletResponse res) {
        logoutSession(req, res); return ApiResponse.of(Map.of("message", "已退出登录"));
    }
    private void logoutSession(HttpServletRequest req, HttpServletResponse res) {
        new SecurityContextLogoutHandler().logout(req, res, SecurityContextHolder.getContext().getAuthentication());
    }
}
