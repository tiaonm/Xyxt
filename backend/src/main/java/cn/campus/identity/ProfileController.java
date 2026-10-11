package cn.campus.identity;

import cn.campus.auth.CampusPrincipal;
import cn.campus.common.ApiResponse;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class ProfileController {
    private final ProfileMapper profiles;
    public ProfileController(ProfileMapper profiles) { this.profiles = profiles; }
    @GetMapping("/api/me/profile") ApiResponse<?> me(@AuthenticationPrincipal CampusPrincipal p) {
        return ApiResponse.of(profiles.byUserId(p.id()));
    }
}
