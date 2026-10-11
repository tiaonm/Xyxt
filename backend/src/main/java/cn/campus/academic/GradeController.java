package cn.campus.academic;

import cn.campus.auth.CampusPrincipal;
import cn.campus.common.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class GradeController {
    private final GradeService service;
    public GradeController(GradeService service){this.service=service;}
    @GetMapping("/api/teacher/offerings/{id}/grades") ApiResponse<?> list(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){return ApiResponse.of(service.list(p,id,page,pageSize));}
    @PutMapping("/api/teacher/offerings/{id}/grades") ApiResponse<?> save(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id,@Valid @RequestBody GradeService.Batch body){return ApiResponse.of(service.save(p,id,body));}
    @PostMapping("/api/teacher/offerings/{id}/grades/publish") ApiResponse<?> publish(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id){return ApiResponse.of(service.publish(p,id));}
    @PutMapping("/api/teacher/offerings/{id}/grades/{gradeId}") ApiResponse<?> correct(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id,@PathVariable long gradeId,@Valid @RequestBody GradeService.Correction body){return ApiResponse.of(service.correct(p,id,gradeId,body));}
    @GetMapping("/api/teacher/offerings/{id}/grades/{gradeId}/changes") ApiResponse<?> changes(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id,@PathVariable long gradeId,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){return ApiResponse.of(service.changes(p,id,gradeId,page,pageSize));}
    @GetMapping({"/api/teacher/offerings/{id}/grade-statistics","/api/admin/offerings/{id}/grade-statistics"}) ApiResponse<?> stats(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id){return ApiResponse.of(service.statistics(p,id));}
    @GetMapping("/api/student/grades") ApiResponse<?> student(@AuthenticationPrincipal CampusPrincipal p,@RequestParam(required=false)Long termId,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){return ApiResponse.of(service.studentGrades(p,termId,page,pageSize));}
}
