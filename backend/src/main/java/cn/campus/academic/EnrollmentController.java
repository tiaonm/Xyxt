package cn.campus.academic;

import cn.campus.auth.CampusPrincipal;
import cn.campus.common.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class EnrollmentController {
    private final EnrollmentService service;
    public EnrollmentController(EnrollmentService service){this.service=service;}
    public record Enroll(@NotNull @Positive Long offeringId){}
    @GetMapping("/api/student/offerings") ApiResponse<?> list(@AuthenticationPrincipal CampusPrincipal p,@RequestParam long termId,@RequestParam(defaultValue="")String query,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){return ApiResponse.of(service.list(p,termId,query,page,pageSize));}
    @GetMapping("/api/student/offerings/{id}") ApiResponse<?> detail(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id){return ApiResponse.of(service.detail(p,id));}
    @PostMapping("/api/student/enrollments") ApiResponse<?> enroll(@AuthenticationPrincipal CampusPrincipal p,@Valid @RequestBody Enroll body){return ApiResponse.of(service.enroll(p,body.offeringId()));}
    @PostMapping("/api/student/enrollments/{id}/drop") ApiResponse<?> drop(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id){return ApiResponse.of(service.drop(p,id));}
    @GetMapping("/api/student/enrollments") ApiResponse<?> records(@AuthenticationPrincipal CampusPrincipal p,@RequestParam(required=false)Long termId,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){return ApiResponse.of(service.enrollments(p,termId,page,pageSize));}
    @GetMapping({"/api/student/timetable","/api/teacher/timetable"}) ApiResponse<?> timetable(@AuthenticationPrincipal CampusPrincipal p,@RequestParam long termId,@RequestParam(required=false)Integer week){return ApiResponse.of(service.timetable(p,termId,week));}
}
