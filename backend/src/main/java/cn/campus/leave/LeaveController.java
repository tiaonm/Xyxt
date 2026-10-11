package cn.campus.leave;

import cn.campus.auth.CampusPrincipal;
import cn.campus.common.ApiResponse;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({"/api/student/leaves","/api/teacher/leaves","/api/admin/leaves"})
public class LeaveController {
    private final LeaveService service;
    public LeaveController(LeaveService service){this.service=service;}
    @GetMapping ApiResponse<?> list(@AuthenticationPrincipal CampusPrincipal actor,@RequestParam(defaultValue="")String status,@RequestParam(defaultValue="")String kind,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){return ApiResponse.of(service.list(actor,status,kind,page,pageSize));}
    @GetMapping("/options") ApiResponse<?> options(@AuthenticationPrincipal CampusPrincipal actor){return ApiResponse.of(service.options(actor));}
    @GetMapping("/{id}") ApiResponse<?> detail(@AuthenticationPrincipal CampusPrincipal actor,@PathVariable long id){return ApiResponse.of(service.detail(actor,id));}
    @PostMapping ApiResponse<?> create(@AuthenticationPrincipal CampusPrincipal actor,@RequestBody Map<String,Object> body){return ApiResponse.of(service.create(actor,body));}
    @PostMapping("/{id}/review") ApiResponse<?> review(@AuthenticationPrincipal CampusPrincipal actor,@PathVariable long id,@RequestBody Map<String,Object> body){return ApiResponse.of(service.review(actor,id,body));}
    @PostMapping("/{id}/withdraw") ApiResponse<?> withdraw(@AuthenticationPrincipal CampusPrincipal actor,@PathVariable long id,@RequestBody Map<String,Object> body){return ApiResponse.of(service.withdraw(actor,id,body));}
}
