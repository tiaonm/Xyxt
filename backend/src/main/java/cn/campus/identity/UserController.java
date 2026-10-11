package cn.campus.identity;

import cn.campus.auth.CampusPrincipal;
import cn.campus.common.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/users")
public class UserController {
    private final UserService users;
    public UserController(UserService users) { this.users = users; }
    public record Status(@NotNull Boolean enabled) {}
    @GetMapping ApiResponse<?> list(@RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int pageSize,
                                    @RequestParam(defaultValue="") String query) {
        return ApiResponse.of(users.list(page, pageSize, query));
    }
    @GetMapping("/{id}") ApiResponse<?> get(@PathVariable long id) { return ApiResponse.of(users.get(id)); }
    @PostMapping ApiResponse<?> create(@AuthenticationPrincipal CampusPrincipal p, @Valid @RequestBody UserService.CreateUser body) {
        return ApiResponse.of(users.create(p, body));
    }
    @PutMapping("/{id}/status") ApiResponse<?> status(@AuthenticationPrincipal CampusPrincipal p, @PathVariable long id, @Valid @RequestBody Status body) {
        return ApiResponse.of(users.setStatus(p, id, body.enabled()));
    }
    @PostMapping("/{id}/reset-password") ApiResponse<?> reset(@AuthenticationPrincipal CampusPrincipal p, @PathVariable long id) {
        return ApiResponse.of(Map.of("temporaryPassword", users.resetPassword(p, id), "mustChangePassword", true));
    }
}
