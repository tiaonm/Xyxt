package cn.campus.notification;

import cn.campus.auth.CampusPrincipal;
import cn.campus.common.ApiResponse;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/notifications")
public class NotificationController {
    private final NotificationService service;
    public NotificationController(NotificationService service){this.service=service;}
    @GetMapping ApiResponse<?> list(@AuthenticationPrincipal CampusPrincipal p,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){return ApiResponse.of(service.list(p.id(),page,pageSize));}
    @GetMapping("/unread-count") ApiResponse<?> unread(@AuthenticationPrincipal CampusPrincipal p){return ApiResponse.of(Map.of("count",service.unread(p.id())));}
    @PostMapping("/{id}/read") ApiResponse<?> read(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id){service.read(p.id(),id);return ApiResponse.of(Map.of("read",true));}
    @PostMapping("/read-all") ApiResponse<?> readAll(@AuthenticationPrincipal CampusPrincipal p){service.readAll(p.id());return ApiResponse.of(Map.of("read",true));}
}
