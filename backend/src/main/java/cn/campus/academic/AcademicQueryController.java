package cn.campus.academic;

import cn.campus.common.ApiResponse;
import java.util.*;
import org.springframework.web.bind.annotation.*;

/** Read models expose only non-sensitive lookup data to authenticated users. */
@RestController
public class AcademicQueryController {
    private final CampusStore db;
    public AcademicQueryController(CampusStore db){this.db=db;}
    @GetMapping("/api/me/terms") ApiResponse<?> terms(@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){return ApiResponse.of(db.page("SELECT * FROM term WHERE status IN ('ACTIVE','ARCHIVED') ORDER BY start_date DESC",List.of(),page,pageSize));}
    @GetMapping("/api/me/interest-tags") ApiResponse<?> tags(@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="100")int pageSize){return ApiResponse.of(db.page("SELECT * FROM interest_tag ORDER BY code",List.of(),page,pageSize));}
    @GetMapping("/api/admin/courses/{id}/tags") ApiResponse<?> courseTags(@PathVariable long id){db.one("SELECT id FROM course WHERE id=?",id);return ApiResponse.of(CampusStore.views(db.rows("SELECT t.* FROM course_tag c JOIN interest_tag t ON t.id=c.tag_id WHERE c.course_id=? ORDER BY t.code",id)));}
    @GetMapping("/api/admin/dashboard") ApiResponse<?> dashboard(@RequestParam(required=false)Long termId){
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("studentCount",db.count("SELECT COUNT(*) FROM student WHERE enabled=TRUE"));
        result.put("teacherCount",db.count("SELECT COUNT(*) FROM teacher WHERE enabled=TRUE"));
        result.put("classCount",db.count("SELECT COUNT(*) FROM school_class WHERE enabled=TRUE"));
        result.put("courseCount",db.count("SELECT COUNT(*) FROM course WHERE enabled=TRUE"));
        String where=termId==null?"":" AND o.term_id=?";Object[] args=termId==null?new Object[0]:new Object[]{termId};
        if(termId!=null)db.one("SELECT id FROM term WHERE id=?",termId);
        result.put("offeringCount",db.count("SELECT COUNT(*) FROM course_offering o WHERE o.status IN ('PUBLISHED','CLOSED')"+where,args));
        result.put("enrollmentCount",db.count("SELECT COUNT(*) FROM enrollment e JOIN course_offering o ON o.id=e.offering_id WHERE e.status='ENROLLED'"+where,args));
        result.put("unpublishedGradeCount",db.count("SELECT COUNT(*) FROM enrollment e JOIN course_offering o ON o.id=e.offering_id LEFT JOIN grade g ON g.enrollment_id=e.id WHERE e.status='ENROLLED' AND g.published_at IS NULL"+where,args));
        return ApiResponse.of(result);
    }
    @GetMapping("/api/admin/grades") ApiResponse<?> grades(@RequestParam(required=false)Long termId,@RequestParam(required=false)Long offeringId,@RequestParam(required=false)Long studentId,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){
        String sql="SELECT g.*,e.student_id,e.offering_id,s.student_no,s.name student_name,o.term_id,o.code offering_code,c.name course_name FROM grade g JOIN enrollment e ON e.id=g.enrollment_id JOIN student s ON s.id=e.student_id JOIN course_offering o ON o.id=e.offering_id JOIN course c ON c.id=o.course_id WHERE 1=1";List<Object> args=new ArrayList<>();
        if(termId!=null){sql+=" AND o.term_id=?";args.add(termId);}if(offeringId!=null){sql+=" AND o.id=?";args.add(offeringId);}if(studentId!=null){sql+=" AND s.id=?";args.add(studentId);}
        return ApiResponse.of(db.page(sql+" ORDER BY g.id DESC",args,page,pageSize));
    }
    @GetMapping("/api/admin/enrollments") ApiResponse<?> enrollments(@RequestParam(required=false)Long termId,@RequestParam(required=false)Long offeringId,@RequestParam(required=false)Long studentId,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){
        String sql="SELECT e.id,e.status,e.enrolled_at,s.name student_name,s.student_no,cl.name class_name,o.code offering_code,o.credit_snapshot,c.name course_name,t.name term_name,tr.name teacher_name FROM enrollment e JOIN student s ON s.id=e.student_id JOIN school_class cl ON cl.id=s.class_id JOIN course_offering o ON o.id=e.offering_id JOIN course c ON c.id=o.course_id JOIN term t ON t.id=o.term_id JOIN teacher tr ON tr.id=o.teacher_id WHERE e.status='ENROLLED'";
        List<Object> args=new ArrayList<>();
        if(termId!=null){sql+=" AND o.term_id=?";args.add(termId);}if(offeringId!=null){sql+=" AND o.id=?";args.add(offeringId);}if(studentId!=null){sql+=" AND s.id=?";args.add(studentId);}
        return ApiResponse.of(db.page(sql+" ORDER BY e.id DESC",args,page,pageSize));
    }
    @GetMapping("/api/admin/audit-logs") ApiResponse<?> audit(@RequestParam(required=false)String eventType,@RequestParam(defaultValue="1")int page,@RequestParam(defaultValue="20")int pageSize){
        Input.require(eventType==null||eventType.length()<=64,"INVALID_QUERY","事件类型过长");
        return ApiResponse.of(db.page("SELECT * FROM audit_log"+(eventType==null?"":" WHERE event_type=?")+" ORDER BY id DESC",eventType==null?List.of():List.of(eventType),page,pageSize));
    }
}
