package cn.campus.insight;

import cn.campus.auth.CampusPrincipal;
import cn.campus.common.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class InsightController {
    private final InsightService service;
    public InsightController(InsightService service){this.service=service;}
    public record Interests(@NotNull @PositiveOrZero Long version,@NotNull @Size(max=100)List<@NotNull @Positive Long> ids){}
    private void student(CampusPrincipal p){if(!p.role().equals("STUDENT"))throw new BusinessException(403,"FORBIDDEN","仅学生可设置兴趣偏好");}
    @GetMapping("/api/me/interests")ApiResponse<?> interests(@AuthenticationPrincipal CampusPrincipal p){student(p);return ApiResponse.of(service.interests(p));}
    @PutMapping("/api/me/interests")ApiResponse<?> interests(@AuthenticationPrincipal CampusPrincipal p,@Valid @RequestBody Interests body){student(p);return ApiResponse.of(service.interests(p,body.version(),body.ids()));}
    @GetMapping("/api/student/insights")ApiResponse<?> insights(@AuthenticationPrincipal CampusPrincipal p){return ApiResponse.of(service.insights(p));}
    @GetMapping("/api/student/recommendations")ApiResponse<?> recommendations(@AuthenticationPrincipal CampusPrincipal p,@RequestParam long termId,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){return ApiResponse.of(service.recommendations(p,termId,page,pageSize));}
}
