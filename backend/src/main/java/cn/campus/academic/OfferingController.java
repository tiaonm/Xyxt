package cn.campus.academic;

import cn.campus.auth.CampusPrincipal;
import cn.campus.common.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public class OfferingController {
    private final OfferingService service;
    public OfferingController(OfferingService service){this.service=service;}
    public record Transition(@NotNull @PositiveOrZero Long version,@Size(max=500)String reason){}
    @GetMapping("/api/admin/offerings")ApiResponse<?> list(@RequestParam(required=false)Long termId,@RequestParam(required=false)Long teacherId,@RequestParam(required=false)String status,@RequestParam(defaultValue="")String query,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){return ApiResponse.of(service.list(termId,teacherId,status,query,page,pageSize));}
    @GetMapping("/api/admin/offerings/{id}")ApiResponse<?> get(@PathVariable long id){return ApiResponse.of(service.detail(id));}
    @PostMapping("/api/admin/offerings")ApiResponse<?> create(@AuthenticationPrincipal CampusPrincipal p,@Valid @RequestBody OfferingService.Save body){return ApiResponse.of(service.save(p,null,body));}
    @PutMapping("/api/admin/offerings/{id}")ApiResponse<?> edit(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id,@Valid @RequestBody OfferingService.Save body){return ApiResponse.of(service.save(p,id,body));}
    @PostMapping("/api/admin/offerings/{id}/{action:publish|close|cancel}")ApiResponse<?> transition(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id,@PathVariable String action,@Valid @RequestBody Transition body){return ApiResponse.of(service.transition(p,id,action,body.version(),body.reason()));}
    @DeleteMapping("/api/admin/offerings/{id}")ApiResponse<?> delete(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id,@RequestParam long version){service.delete(p,id,version);return ApiResponse.of(Map.of("deleted",true));}
    @GetMapping("/api/admin/offerings/{id}/enrollments")ApiResponse<?> enrollments(@PathVariable long id,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){service.detail(id);return ApiResponse.of(service.enrollments(id,page,pageSize,false));}
    @GetMapping("/api/teacher/offerings")ApiResponse<?> teacher(@AuthenticationPrincipal CampusPrincipal p,@RequestParam(required=false)Long termId,@RequestParam(required=false)String status,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){return ApiResponse.of(service.list(termId,service.teacherId(p),status,"",page,pageSize));}
    @GetMapping("/api/teacher/dashboard")ApiResponse<?> teacherDashboard(@AuthenticationPrincipal CampusPrincipal p,@RequestParam(required=false)Long termId){return ApiResponse.of(service.teacherDashboard(p,termId));}
    @GetMapping("/api/teacher/enrollments")ApiResponse<?> teacherEnrollments(@AuthenticationPrincipal CampusPrincipal p,@RequestParam(required=false)Long termId,@RequestParam(required=false)Long offeringId,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){return ApiResponse.of(service.teacherEnrollments(p,termId,offeringId,page,pageSize));}
    @GetMapping("/api/teacher/offerings/{id}")ApiResponse<?> teacherDetail(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id){service.teacherOffering(p,id);return ApiResponse.of(service.detail(id));}
    @GetMapping("/api/teacher/offerings/{id}/students")ApiResponse<?> students(@AuthenticationPrincipal CampusPrincipal p,@PathVariable long id,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){service.teacherOffering(p,id);return ApiResponse.of(service.enrollments(id,page,pageSize,true));}
}
