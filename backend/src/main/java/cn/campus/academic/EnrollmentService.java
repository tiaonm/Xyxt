package cn.campus.academic;

import cn.campus.auth.CampusPrincipal;
import cn.campus.audit.AuditService;
import cn.campus.common.BusinessException;
import cn.campus.notification.NotificationService;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static cn.campus.academic.Input.require;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class EnrollmentService {
    public record Reason(String code, String message) {}
    private final CampusStore db;
    private final ScheduleService schedule;
    private final OfferingService offerings;
    private final NotificationService notices;
    private final AuditService audit;
    public EnrollmentService(CampusStore db, ScheduleService schedule, OfferingService offerings,
                             NotificationService notices, AuditService audit) {
        this.db=db; this.schedule=schedule; this.offerings=offerings; this.notices=notices; this.audit=audit;
    }
    public CampusStore.Row student(CampusPrincipal actor) {
        return db.one("SELECT s.*,c.major_id,c.entry_year,c.enabled class_enabled,m.enabled major_enabled FROM student s JOIN sys_user u ON u.id=s.user_id JOIN school_class c ON c.id=s.class_id JOIN major m ON m.id=c.major_id WHERE s.user_id=? AND s.enabled=TRUE AND u.enabled=TRUE",actor.id());
    }
    public static boolean inWindow(Instant now, Instant start, Instant end) {
        return !now.isBefore(start) && now.isBefore(end);
    }
    private boolean scope(CampusStore.Row student, long offering) {
        return (db.count("SELECT COUNT(*) FROM offering_major WHERE offering_id=?",offering)==0
            || db.count("SELECT COUNT(*) FROM offering_major WHERE offering_id=? AND major_id=?",offering,student.id("major_id"))>0)
            && (db.count("SELECT COUNT(*) FROM offering_entry_year WHERE offering_id=?",offering)==0
            || db.count("SELECT COUNT(*) FROM offering_entry_year WHERE offering_id=? AND entry_year=?",offering,student.id("entry_year"))>0);
    }
    /** The recommendation layer must use these same reasons; mutation rechecks them under the database lock. */
    public List<Reason> reasons(CampusStore.Row s, CampusStore.Row o, CampusStore.Row term, Instant now) {
        List<Reason> reasons=new ArrayList<>(); long id=o.id("id"), student=s.id("id");
        if(!term.text("status").equals("ACTIVE")) reasons.add(new Reason("TERM_NOT_ACTIVE","学期未启用或已归档"));
        if(!inWindow(now,term.instant("selection_start"),term.instant("selection_end"))) reasons.add(new Reason("SELECTION_CLOSED","当前不在选课时间内"));
        if(!o.text("status").equals("PUBLISHED")) reasons.add(new Reason("OFFERING_UNAVAILABLE","开课班暂不可选"));
        if(!s.yes("class_enabled") || !s.yes("major_enabled") || db.count("SELECT COUNT(*) FROM course c JOIN teacher t ON t.id=? JOIN sys_user u ON u.id=t.user_id WHERE c.id=? AND c.enabled=TRUE AND t.enabled=TRUE AND u.enabled=TRUE",o.id("teacher_id"),o.id("course_id"))==0)
            reasons.add(new Reason("INACTIVE_RECORD","关联专业、班级、课程或教师已停用"));
        if(!scope(s,id)) reasons.add(new Reason("SCOPE_MISMATCH","专业或年级不在选课范围内"));
        if(db.count("SELECT COUNT(*) FROM enrollment WHERE offering_id=? AND status='ENROLLED'",id)>=o.id("capacity")) reasons.add(new Reason("ENROLLMENT_FULL","开课班名额已满"));
        if(db.count("SELECT COUNT(*) FROM enrollment e JOIN course_offering x ON x.id=e.offering_id WHERE e.student_id=? AND e.status='ENROLLED' AND x.term_id=? AND x.course_id=?",student,o.id("term_id"),o.id("course_id"))>0)
            reasons.add(new Reason("ALREADY_ENROLLED_COURSE","本学期已选择该课程的开课班"));
        BigDecimal credits=db.one("SELECT COALESCE(SUM(x.credit_snapshot),0) credits FROM enrollment e JOIN course_offering x ON x.id=e.offering_id WHERE e.student_id=? AND e.status='ENROLLED' AND x.term_id=?",student,o.id("term_id")).decimal("credits");
        if(credits.add(o.decimal("credit_snapshot")).compareTo(term.decimal("credit_limit"))>0) reasons.add(new Reason("CREDIT_LIMIT","超过本学期选课学分上限"));
        for(var prerequisite:db.rows("SELECT p.prerequisite_course_id,c.name FROM offering_prerequisite p JOIN course c ON c.id=p.prerequisite_course_id WHERE p.offering_id=?",id)) {
            long passed=db.count("SELECT COUNT(*) FROM enrollment e JOIN course_offering x ON x.id=e.offering_id JOIN term tr ON tr.id=x.term_id JOIN grade g ON g.enrollment_id=e.id WHERE e.student_id=? AND e.status='ENROLLED' AND x.course_id=? AND tr.start_date<? AND g.published_at IS NOT NULL AND g.score>=tr.pass_score",student,prerequisite.id("prerequisite_course_id"),term.get("start_date"));
            if(passed==0) reasons.add(new Reason("PREREQUISITE_NOT_MET","先修课程尚未通过："+prerequisite.text("name")));
        }
        var desired=schedule.slots(id);
        for(var other:db.rows("SELECT x.id,c.name FROM enrollment e JOIN course_offering x ON x.id=e.offering_id JOIN course c ON c.id=x.course_id WHERE e.student_id=? AND e.status='ENROLLED' AND x.term_id=? AND x.id<>?",student,o.id("term_id"),id)) {
            for(var a:desired) for(var b:schedule.slots(other.id("id"))) if(ScheduleService.overlaps(a,b)) {
                var weeks=a.weeks().stream().filter(b.weeks()::contains).sorted().toList();
                reasons.add(new Reason("SCHEDULE_CONFLICT","与"+other.text("name")+"冲突：星期"+a.weekday()+"第"+Math.max(a.startPeriod(),b.startPeriod())+"至"+Math.min(a.endPeriod(),b.endPeriod())+"节，周次"+weeks));
            }
        }
        return reasons;
    }
    @SuppressWarnings("unchecked")
    public Map<String,Object> list(CampusPrincipal actor, long termId, String query, int page, int size) {
        var s=student(actor); var term=db.one("SELECT * FROM term WHERE id=?",termId);
        require(query.length()<=100,"INVALID_QUERY","查询词过长");
        var result=db.page(OfferingService.SELECT+" WHERE o.term_id=? AND o.status IN ('PUBLISHED','CLOSED') AND CONCAT(o.code,' ',c.name) LIKE ? AND (NOT EXISTS(SELECT 1 FROM offering_major m WHERE m.offering_id=o.id) OR EXISTS(SELECT 1 FROM offering_major m WHERE m.offering_id=o.id AND m.major_id=?)) AND (NOT EXISTS(SELECT 1 FROM offering_entry_year y WHERE y.offering_id=o.id) OR EXISTS(SELECT 1 FROM offering_entry_year y WHERE y.offering_id=o.id AND y.entry_year=?)) ORDER BY o.id",List.of(termId,"%"+query+"%",s.id("major_id"),s.id("entry_year")),page,size);
        for(var item:(List<Map<String,Object>>)result.get("items")) {
            long id=Long.parseLong(item.get("id").toString());var o=db.one("SELECT * FROM course_offering WHERE id=?",id);
            var reasons=reasons(s,o,term,Instant.now());item.put("eligible",reasons.isEmpty());item.put("reasons",reasons);
            item.put("remaining",o.id("capacity")-((Number)item.get("enrolledCount")).longValue());item.put("slots",schedule.slots(id));
        }
        return result;
    }
    public Map<String,Object> detail(CampusPrincipal actor,long id) {
        var s=student(actor); var o=db.one("SELECT * FROM course_offering WHERE id=? AND status IN ('PUBLISHED','CLOSED')",id);
        if(!scope(s,id)) throw BusinessException.missing();
        var result=offerings.detail(id); var reasons=reasons(s,o,db.one("SELECT * FROM term WHERE id=?",o.id("term_id")),Instant.now());
        result.put("eligible",reasons.isEmpty()); result.put("reasons",reasons); return result;
    }
    public Map<String,Object> enroll(CampusPrincipal actor,long id) {
        db.sharedGate();
        db.one("SELECT id FROM student WHERE user_id=? FOR UPDATE",actor.id());
        var s=student(actor); var o=db.lockOffering(id); var term=db.one("SELECT * FROM term WHERE id=?",o.id("term_id"));
        var existing=db.optional("SELECT * FROM enrollment WHERE student_id=? AND offering_id=?",s.id("id"),id);
        if(existing!=null && existing.text("status").equals("ENROLLED")) return enrollmentResult(existing,true);
        var reasons=reasons(s,o,term,Instant.now());
        if(!reasons.isEmpty()) throw BusinessException.conflict(reasons.getFirst().code(),reasons.getFirst().message());
        long enrollment;
        if(existing==null) enrollment=db.insert("INSERT INTO enrollment(student_id,offering_id) VALUES(?,?)",s.id("id"),id);
        else {
            require(db.count("SELECT COUNT(*) FROM grade WHERE enrollment_id=?",existing.id("id"))==0,"GRADES_EXIST","已有成绩记录，不能重新选课");
            enrollment=existing.id("id"); db.update("UPDATE enrollment SET status='ENROLLED',enrolled_at=UTC_TIMESTAMP(3),dropped_at=NULL,version=version+1 WHERE id=?",enrollment);
        }
        notices.send(actor.id(),"ENROLLMENT_CREATED","ENROLLMENT",enrollment,"选课成功",o.text("code")+"已加入课表。");
        audit.record(actor.id(),"ENROLLMENT_CREATED","ENROLLMENT",enrollment,null);
        return enrollmentResult(db.one("SELECT * FROM enrollment WHERE id=?",enrollment),false);
    }
    public Map<String,Object> drop(CampusPrincipal actor,long id) {
        db.sharedGate();
        db.one("SELECT id FROM student WHERE user_id=? FOR UPDATE",actor.id());
        var s=student(actor); var e=db.one("SELECT * FROM enrollment WHERE id=? AND student_id=?",id,s.id("id"));
        if(e.text("status").equals("DROPPED")) return enrollmentResult(e,true);
        var o=db.lockOffering(e.id("offering_id")); var term=db.one("SELECT * FROM term WHERE id=?",o.id("term_id"));
        if(!term.text("status").equals("ACTIVE") || !inWindow(Instant.now(),term.instant("selection_start"),term.instant("drop_end"))) throw BusinessException.conflict("DROP_CLOSED","当前不在退课时间内");
        require(e.text("status").equals("ENROLLED"),"INVALID_STATE","修读记录已取消");
        require(db.count("SELECT COUNT(*) FROM grade WHERE enrollment_id=?",id)==0,"GRADES_EXIST","已有成绩记录，不能退课");
        db.update("UPDATE enrollment SET status='DROPPED',dropped_at=UTC_TIMESTAMP(3),version=version+1 WHERE id=?",id);
        notices.send(actor.id(),"ENROLLMENT_DROPPED","ENROLLMENT",id,"退课成功",o.text("code")+"已从课表移除。");
        audit.record(actor.id(),"ENROLLMENT_DROPPED","ENROLLMENT",id,null);
        return enrollmentResult(db.one("SELECT * FROM enrollment WHERE id=?",id),false);
    }
    private Map<String,Object> enrollmentResult(CampusStore.Row row,boolean replayed){var result=CampusStore.view(row);result.put("replayed",replayed);return result;}
    public Map<String,Object> enrollments(CampusPrincipal actor,Long term,int page,int size) {
        var args=new ArrayList<Object>(); args.add(student(actor).id("id")); if(term!=null)args.add(term);
        return db.page("SELECT e.*,o.code offering_code,o.term_id,o.credit_snapshot,o.category_snapshot,c.name course_name,t.name teacher_name FROM enrollment e JOIN course_offering o ON o.id=e.offering_id JOIN course c ON c.id=o.course_id JOIN teacher t ON t.id=o.teacher_id WHERE e.student_id=?"+(term==null?"":" AND o.term_id=?")+" ORDER BY e.id DESC",args,page,size);
    }
    public Object timetable(CampusPrincipal actor,long termId,Integer week) {
        var term=db.one("SELECT * FROM term WHERE id=?",termId);
        require(week==null || week>=1 && week<=term.number("week_count"),"INVALID_WEEK","周次超出学期范围");
        String sql=OfferingService.SELECT;
        List<Object> args=new ArrayList<>(); args.add(termId);
        if(actor.role().equals("TEACHER")) {sql+=" WHERE o.term_id=? AND o.teacher_id=? AND o.status IN ('PUBLISHED','CLOSED')";args.add(offerings.teacherId(actor));}
        else {sql+=" WHERE o.term_id=? AND EXISTS(SELECT 1 FROM enrollment e WHERE e.offering_id=o.id AND e.student_id=? AND e.status='ENROLLED')";args.add(student(actor).id("id"));}
        List<Map<String,Object>> result=new ArrayList<>();
        for(var o:db.rows(sql+" ORDER BY o.id",args.toArray())) {
            var slots=schedule.slots(o.id("id")).stream().filter(s->week==null||s.weeks().contains(week)).toList();
            if(!slots.isEmpty()){var item=CampusStore.view(o);item.put("slots",slots);result.add(item);}
        }
        return Map.of("term",CampusStore.view(term),"periods",CampusStore.views(db.rows("SELECT * FROM period_definition WHERE term_id=? ORDER BY period_no",termId)),"offerings",result);
    }
}
