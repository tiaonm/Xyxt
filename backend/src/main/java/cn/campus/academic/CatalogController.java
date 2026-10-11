package cn.campus.academic;

import cn.campus.auth.CampusPrincipal;
import cn.campus.common.ApiResponse;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin")
public class CatalogController {
    private final CatalogService service;
    public CatalogController(CatalogService service){this.service=service;}
    public record IdList(@NotNull @PositiveOrZero Long version,@NotNull @Size(max=100) List<@NotNull @Positive Long> ids){}
    public record Periods(@NotNull @PositiveOrZero Long version,@NotNull @Size(min=1,max=24) List<CatalogService.Period> periods){}
    @GetMapping("/{resource}") ApiResponse<?> list(@PathVariable String resource,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize,@RequestParam(defaultValue="")String query,@RequestParam(required=false)Long classId,@RequestParam(required=false)Boolean enabled){return ApiResponse.of(service.list(resource,page,pageSize,query,classId,enabled));}
    @GetMapping("/{resource}/{id}") ApiResponse<?> get(@PathVariable String resource,@PathVariable long id){return ApiResponse.of(service.get(resource,id));}
    @PostMapping("/{resource}") ApiResponse<?> create(@AuthenticationPrincipal CampusPrincipal actor,@PathVariable String resource,@RequestBody Map<String,Object> body){return ApiResponse.of(service.save(actor,resource,null,body));}
    @PutMapping("/{resource}/{id}") ApiResponse<?> update(@AuthenticationPrincipal CampusPrincipal actor,@PathVariable String resource,@PathVariable long id,@RequestBody Map<String,Object> body){return ApiResponse.of(service.save(actor,resource,id,body));}
    @DeleteMapping("/{resource}/{id}") ApiResponse<?> delete(@AuthenticationPrincipal CampusPrincipal actor,@PathVariable String resource,@PathVariable long id,@RequestParam long version){service.delete(actor,resource,id,version);return ApiResponse.of(Map.of("deleted",true));}
    @GetMapping("/courses/{id}/prerequisites") ApiResponse<?> prerequisites(@PathVariable long id){return ApiResponse.of(service.prerequisites(id));}
    @PutMapping("/courses/{id}/prerequisites") ApiResponse<?> prerequisites(@AuthenticationPrincipal CampusPrincipal actor,@PathVariable long id,@Valid @RequestBody IdList body){service.prerequisites(actor,id,body.version(),body.ids());return ApiResponse.of(service.get("courses",id));}
    @PutMapping("/courses/{id}/tags") ApiResponse<?> tags(@AuthenticationPrincipal CampusPrincipal actor,@PathVariable long id,@Valid @RequestBody IdList body){service.tags(actor,id,body.version(),body.ids());return ApiResponse.of(service.get("courses",id));}
    @GetMapping("/terms/{id}/periods") ApiResponse<?> periods(@PathVariable long id){return ApiResponse.of(service.periods(id));}
    @PutMapping("/terms/{id}/periods") ApiResponse<?> periods(@AuthenticationPrincipal CampusPrincipal actor,@PathVariable long id,@Valid @RequestBody Periods body){service.periods(actor,id,body.version(),body.periods());return ApiResponse.of(service.get("terms",id));}
}
