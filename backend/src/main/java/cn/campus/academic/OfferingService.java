package cn.campus.academic;

import cn.campus.auth.CampusPrincipal;
import cn.campus.audit.AuditService;
import cn.campus.common.BusinessException;
import cn.campus.notification.NotificationService;
import cn.campus.academic.ScheduleService.Slot;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static cn.campus.academic.Input.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class OfferingService {
    public record Save(@NotBlank @Size(max=48)String code,@NotNull @Positive Long courseId,@NotNull @Positive Long termId,
                       @NotNull @Positive Long teacherId,@Min(1)@Max(10000)int capacity,
                       @NotNull @Size(max=100)List<@NotNull @Positive Long> majorIds,
                       @NotNull @Size(max=100)List<@NotNull @Min(2000)@Max(2200)Integer> entryYears,
                       @NotNull @Size(max=20)List<@NotNull @Valid Slot> slots, @PositiveOrZero Long version){}
    private final CampusStore db;private final CatalogService catalog;private final ScheduleService schedule;private final AuditService audit;private final NotificationService notices;
    public OfferingService(CampusStore db,CatalogService catalog,ScheduleService schedule,AuditService audit,NotificationService notices){this.db=db;this.catalog=catalog;this.schedule=schedule;this.audit=audit;this.notices=notices;}
    public static final String SELECT="SELECT o.*,c.name course_name,t.name teacher_name,tr.name term_name,(SELECT COUNT(*) FROM enrollment e WHERE e.offering_id=o.id AND e.status='ENROLLED') enrolled_count FROM course_offering o JOIN course c ON c.id=o.course_id JOIN teacher t ON t.id=o.teacher_id JOIN term tr ON tr.id=o.term_id";
    public Map<String,Object> list(Long termId,Long teacherId,String state,String query,int page,int size){
        require(query.length()<=100,"INVALID_QUERY","查询词过长");String sql=SELECT+" WHERE CONCAT(o.code,' ',c.name) LIKE ?";List<Object>args=new ArrayList<>();args.add("%"+query+"%");
        if(termId!=null){sql+=" AND o.term_id=?";args.add(termId);}if(teacherId!=null){sql+=" AND o.teacher_id=?";args.add(teacherId);}if(state!=null&&!state.isBlank()){sql+=" AND o.status=?";args.add(state);}
        return db.page(sql+" ORDER BY o.id",args,page,size);
    }
    public Map<String,Object> detail(long id){var row=db.one(SELECT+" WHERE o.id=?",id);var result=CampusStore.view(row);result.put("remaining",row.number("capacity")-row.id("enrolled_count"));result.put("slots",schedule.slots(id));result.put("majorIds",db.rows("SELECT major_id FROM offering_major WHERE offering_id=? ORDER BY major_id",id).stream().map(r->String.valueOf(r.id("major_id"))).toList());result.put("entryYears",db.rows("SELECT entry_year FROM offering_entry_year WHERE offering_id=? ORDER BY entry_year",id).stream().map(r->r.number("entry_year")).toList());result.put("prerequisiteCourseIds",db.rows("SELECT prerequisite_course_id FROM offering_prerequisite WHERE offering_id=? ORDER BY prerequisite_course_id",id).stream().map(r->String.valueOf(r.id("prerequisite_course_id"))).toList());return result;}
    public Map<String,Object> save(CampusPrincipal actor,Long id,Save b){
        db.gate();var term=db.term(b.termId());ensureMutable(term);catalog.active("course",b.courseId());catalog.active("teacher",b.teacherId());ids(b.majorIds());for(long major:b.majorIds())catalog.active("major",major);
        require(new HashSet<>(b.entryYears()).size()==b.entryYears().size(),"INVALID_SCOPE","年级不能重复");schedule.validate(term,b.slots());
        CampusStore.Row old=id==null?null:db.one("SELECT * FROM course_offering WHERE id=? FOR UPDATE",id);
        if(old!=null){
            require(b.version()!=null,"VERSION_REQUIRED","请携带版本号");CampusStore.version(old,b.version());
            require(old.id("course_id")==b.courseId()&&old.id("term_id")==b.termId(),"IMMUTABLE_OFFERING","课程及学期不能更改，请新建开课班");
            require(!old.text("status").equals("CANCELLED"),"OFFERING_UNAVAILABLE","已取消开课班不能修改");
            require(b.capacity()>=db.count("SELECT COUNT(*) FROM enrollment WHERE offering_id=? AND status='ENROLLED'",id),"CAPACITY_TOO_SMALL","容量不能小于有效选课人数");
            if(!old.text("status").equals("DRAFT")){
                Set<Long>majors=new HashSet<>(db.rows("SELECT major_id FROM offering_major WHERE offering_id=?",id).stream().map(r->r.id("major_id")).toList());
                Set<Integer>years=new HashSet<>(db.rows("SELECT entry_year FROM offering_entry_year WHERE offering_id=?",id).stream().map(r->r.number("entry_year")).toList());
                require(majors.equals(new HashSet<>(b.majorIds()))&&years.equals(new HashSet<>(b.entryYears())),"SCOPE_FROZEN","已发布课程的选课范围不能更改");
                require(!b.slots().isEmpty(),"SCHEDULE_REQUIRED","已发布课程不能移除全部时段");schedule.ensureAvailable(id,b.termId(),b.teacherId(),b.slots());
            }
        }
        var course=db.one("SELECT * FROM course WHERE id=?",b.courseId());
        if(old==null)id=db.insert("INSERT INTO course_offering(code,course_id,term_id,teacher_id,capacity,credit_snapshot,category_snapshot) VALUES(?,?,?,?,?,?,?)",b.code().trim(),b.courseId(),b.termId(),b.teacherId(),b.capacity(),course.get("credits"),course.text("category"));
        else db.update("UPDATE course_offering SET code=?,teacher_id=?,capacity=?,version=version+1 WHERE id=?",b.code().trim(),b.teacherId(),b.capacity(),id);
        if(old==null||old.text("status").equals("DRAFT")){
            db.update("DELETE FROM offering_major WHERE offering_id=?",id);for(long major:b.majorIds())db.update("INSERT INTO offering_major VALUES(?,?)",id,major);
            db.update("DELETE FROM offering_entry_year WHERE offering_id=?",id);for(int year:b.entryYears())db.update("INSERT INTO offering_entry_year VALUES(?,?)",id,year);
            snapshot(id,b.courseId());
        }
        schedule.replace(id,b.slots());
        if(old!=null&&!old.text("status").equals("DRAFT")){notices.offering(id,"OFFERING_CHANGED","课程安排已调整",b.code()+"的教学安排已更新，请查看最新课表。");long teacherUser=db.one("SELECT user_id FROM teacher WHERE id=?",b.teacherId()).id("user_id");notices.send(teacherUser,"OFFERING_CHANGED","OFFERING",id,"授课安排已调整",b.code()+"的教学安排已更新。");}
        if(old!=null&&!old.text("status").equals("DRAFT")&&old.id("teacher_id")!=b.teacherId())
            notices.send(db.one("SELECT user_id FROM teacher WHERE id=?",old.id("teacher_id")).id("user_id"),"OFFERING_CHANGED","OFFERING",id,"授课安排已调整",b.code()+"已移交其他教师，请查看最新授课列表。");
        audit.record(actor.id(),old==null?"OFFERING_CREATED":"OFFERING_UPDATED","OFFERING",id,null);return detail(id);
    }
    private void snapshot(long offering,long course){var c=db.one("SELECT * FROM course WHERE id=?",course);db.update("UPDATE course_offering SET credit_snapshot=?,category_snapshot=? WHERE id=?",c.get("credits"),c.text("category"),offering);db.update("DELETE FROM offering_prerequisite WHERE offering_id=?",offering);db.update("INSERT INTO offering_prerequisite(offering_id,prerequisite_course_id) SELECT ?,prerequisite_course_id FROM course_prerequisite WHERE course_id=?",offering,course);}
    public Map<String,Object> transition(CampusPrincipal actor,long id,String action,long version,String reason){
        db.gate();var o=db.one("SELECT * FROM course_offering WHERE id=? FOR UPDATE",id);var term=db.term(o.id("term_id"));ensureMutable(term);
        String target=switch(action){case "publish"->"PUBLISHED";case "close"->"CLOSED";case "cancel"->"CANCELLED";default->throw BusinessException.missing();};
        if(o.text("status").equals(target))return detail(id);CampusStore.version(o,version);
        if(action.equals("publish")){require(o.text("status").equals("DRAFT"),"INVALID_STATE","只能发布草稿开课班");catalog.active("teacher",o.id("teacher_id"));catalog.active("course",o.id("course_id"));var slots=schedule.slots(id);require(!slots.isEmpty(),"SCHEDULE_REQUIRED","请先配置上课时间");schedule.validate(term,slots);schedule.ensureAvailable(id,o.id("term_id"),o.id("teacher_id"),slots);snapshot(id,o.id("course_id"));}
        if(action.equals("close"))require(o.text("status").equals("PUBLISHED"),"INVALID_STATE","只能关闭已发布课程");
        if(action.equals("cancel")){
            require(reason!=null&&!reason.isBlank()&&reason.length()<=500,"REASON_REQUIRED","取消课程必须填写原因");
            if(db.count("SELECT COUNT(*) FROM grade g JOIN enrollment e ON e.id=g.enrollment_id WHERE e.offering_id=? AND g.published_at IS NOT NULL",id)>0)throw BusinessException.conflict("PUBLISHED_GRADES_EXIST","已有发布成绩，不能取消课程");
            notices.offering(id,"OFFERING_CANCELLED","课程已取消",o.text("code")+"已取消："+reason.trim());
            notices.send(db.one("SELECT user_id FROM teacher WHERE id=?",o.id("teacher_id")).id("user_id"),"OFFERING_CANCELLED","OFFERING",id,"授课安排已取消",reason.trim());
            db.update("UPDATE enrollment SET status='CANCELLED',version=version+1 WHERE offering_id=? AND status='ENROLLED'",id);
        }
        db.update("UPDATE course_offering SET status=?,version=version+1 WHERE id=?",target,id);audit.record(actor.id(),"OFFERING_"+target,"OFFERING",id,reason);return detail(id);
    }
    public static void ensureMutable(CampusStore.Row term){if(term.text("status").equals("ARCHIVED"))throw BusinessException.conflict("TERM_ARCHIVED","归档学期不能修改");}
    public void delete(CampusPrincipal actor,long id,long version){db.gate();var o=db.one("SELECT * FROM course_offering WHERE id=?",id);ensureMutable(db.term(o.id("term_id")));CampusStore.version(o,version);require(o.text("status").equals("DRAFT"),"ARCHIVE_ONLY","仅草稿开课班可以删除");schedule.replace(id,List.of());db.update("DELETE FROM offering_major WHERE offering_id=?",id);db.update("DELETE FROM offering_entry_year WHERE offering_id=?",id);db.update("DELETE FROM offering_prerequisite WHERE offering_id=?",id);db.update("DELETE FROM course_offering WHERE id=?",id);audit.record(actor.id(),"OFFERING_DELETED","OFFERING",id,null);}
    public CampusStore.Row teacherOffering(CampusPrincipal actor,long id){return db.one("SELECT o.* FROM course_offering o JOIN teacher t ON t.id=o.teacher_id JOIN sys_user u ON u.id=t.user_id WHERE o.id=? AND t.user_id=? AND t.enabled=TRUE AND u.enabled=TRUE",id,actor.id());}
    public long teacherId(CampusPrincipal actor){return db.one("SELECT id FROM teacher WHERE user_id=? AND enabled=TRUE",actor.id()).id("id");}
    public Map<String,Object> teacherDashboard(CampusPrincipal actor,Long termId){
        List<Object> args=new ArrayList<>();args.add(teacherId(actor));
        String where=" WHERE o.teacher_id=?";
        if(termId!=null){where+=" AND o.term_id=?";args.add(termId);}
        var result=CampusStore.view(db.one("SELECT COUNT(*) offering_count,COALESCE(SUM(o.status='PUBLISHED'),0) published_count,COALESCE(SUM((SELECT COUNT(*) FROM enrollment e WHERE e.offering_id=o.id AND e.status='ENROLLED')),0) enrollment_count FROM course_offering o"+where,args.toArray()));
        result.put("unreadCount",notices.unread(actor.id()));
        return result;
    }
    public Map<String,Object> teacherEnrollments(CampusPrincipal actor,Long termId,Long offeringId,int page,int size){
        String sql="SELECT e.id,e.status,e.enrolled_at,s.student_no,s.name student_name,cl.name class_name,o.id offering_id,o.code offering_code,c.name course_name,t.name term_name FROM enrollment e JOIN student s ON s.id=e.student_id JOIN school_class cl ON cl.id=s.class_id JOIN course_offering o ON o.id=e.offering_id JOIN course c ON c.id=o.course_id JOIN term t ON t.id=o.term_id WHERE e.status='ENROLLED' AND o.teacher_id=?";
        List<Object> args=new ArrayList<>();args.add(teacherId(actor));
        if(termId!=null){sql+=" AND o.term_id=?";args.add(termId);}if(offeringId!=null){sql+=" AND o.id=?";args.add(offeringId);}
        return db.page(sql+" ORDER BY o.id,s.student_no,e.id",args,page,size);
    }
    public Map<String,Object> enrollments(long id,int page,int size,boolean activeOnly){return db.page("SELECT e.*,s.student_no,s.name,c.name class_name FROM enrollment e JOIN student s ON s.id=e.student_id JOIN school_class c ON c.id=s.class_id WHERE e.offering_id=?"+(activeOnly?" AND e.status='ENROLLED'":"")+" ORDER BY s.student_no",List.of(id),page,size);}
}
