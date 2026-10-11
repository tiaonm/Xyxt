package cn.campus.auth;

import cn.campus.common.ErrorWriter;
import cn.campus.identity.UserMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public class SessionGuardFilter extends OncePerRequestFilter {
    private static final Set<String> PASSWORD_ROUTES = Set.of("/api/auth/csrf", "/api/auth/me", "/api/auth/password", "/api/auth/logout");
    private final UserMapper users;
    private final ErrorWriter errors;
    public SessionGuardFilter(UserMapper users, ErrorWriter errors) { this.users = users; this.errors = errors; }
    @Override protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain) throws IOException, ServletException {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CampusPrincipal p) {
            var current = users.sessionState(p.id());
            if (current == null || !current.enabled() || current.credentialVersion() != p.credentialVersion() || !current.role().equals(p.role())) {
                SecurityContextHolder.clearContext();
                var session = req.getSession(false);
                if (session != null) session.invalidate();
                errors.write(req, res, 401, "SESSION_EXPIRED", "登录已失效，请重新登录"); return;
            }
            if (current.mustChangePassword() && !PASSWORD_ROUTES.contains(req.getRequestURI())) {
                errors.write(req, res, 403, "PASSWORD_CHANGE_REQUIRED", "请先修改临时密码"); return;
            }
        }
        chain.doFilter(req, res);
    }
}
