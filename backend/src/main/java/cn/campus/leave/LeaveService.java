package cn.campus.leave;

import cn.campus.academic.CampusStore;
import cn.campus.academic.Input;
import cn.campus.audit.AuditService;
import cn.campus.auth.CampusPrincipal;
import cn.campus.common.BusinessException;
import cn.campus.notification.NotificationService;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static cn.campus.academic.Input.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class LeaveService {
    private final CampusStore db;
    private final NotificationService notices;
    private final AuditService audit;
    public LeaveService(CampusStore db,NotificationService notices,AuditService audit){this.db=db;this.notices=notices;this.audit=audit;}
    private static final String SELECT="SELECT l.*,s.name student_name,s.student_no,cl.name class_name,tr.name reviewer_name,c.name course_name,o.code offering_code,t.name term_name,u.username reviewed_by_name FROM leave_request l JOIN student s ON s.id=l.student_id JOIN school_class cl ON cl.id=l.class_id JOIN teacher tr ON tr.id=l.reviewer_id LEFT JOIN course_offering o ON o.id=l.offering_id LEFT JOIN course c ON c.id=o.course_id LEFT JOIN term t ON t.id=o.term_id LEFT JOIN sys_user u ON u.id=l.reviewed_by";
    private void actor(CampusPrincipal actor,String...roles){
        if(!Set.of(roles).contains(actor.role()))throw new BusinessException(403,"FORBIDDEN","没有操作权限");
        if(db.count("SELECT COUNT(*) FROM sys_user WHERE id=? AND enabled=TRUE AND role=? AND credential_version=?",actor.id(),actor.role(),actor.credentialVersion())!=1)
            throw new BusinessException(401,"SESSION_EXPIRED","登录已失效，请重新登录");
    }
    private CampusStore.Row student(CampusPrincipal actor){return db.one("SELECT s.*,cl.name class_name,cl.mentor_teacher_id FROM student s JOIN school_class cl ON cl.id=s.class_id WHERE s.user_id=? AND s.enabled=TRUE AND cl.enabled=TRUE",actor.id());}
    private String scope(CampusPrincipal actor,List<Object> args){
        if(actor.role().equals("STUDENT")){args.add(actor.id());return "s.user_id=?";}
        if(actor.role().equals("TEACHER")){args.add(actor.id());return "tr.user_id=?";}
        return "1=1";
    }
    public Map<String,Object> list(CampusPrincipal actor,String status,String kind,int page,int size){
        actor(actor,"ADMIN","TEACHER","STUDENT");List<Object> args=new ArrayList<>();String where=scope(actor,args);
        if(!status.isEmpty()){require(Set.of("PENDING","APPROVED","REJECTED","WITHDRAWN").contains(status),"INVALID_STATUS","请假状态无效");where+=" AND l.status=?";args.add(status);}
        if(!kind.isEmpty()){require(Set.of("COURSE","CAMPUS").contains(kind),"INVALID_KIND","请假方式无效");where+=" AND l.kind=?";args.add(kind);}
        return db.page(SELECT+" WHERE "+where+" ORDER BY l.id DESC",args,page,size);
    }
    public Map<String,Object> detail(CampusPrincipal actor,long id){
        actor(actor,"ADMIN","TEACHER","STUDENT");List<Object> args=new ArrayList<>();String where=scope(actor,args);args.add(id);
        var result=CampusStore.view(db.one(SELECT+" WHERE "+where+" AND l.id=?",args.toArray()));
        result.put("actions",CampusStore.views(db.rows("SELECT a.id,a.action,a.note,a.created_at,u.username actor_name,u.role actor_role FROM leave_action a JOIN sys_user u ON u.id=a.actor_id WHERE a.leave_id=? ORDER BY a.id",id)));
        return result;
    }
    private CampusStore.Row reviewer(long id){
        var result=db.optional("SELECT tr.* FROM teacher tr JOIN sys_user u ON u.id=tr.user_id WHERE tr.id=? AND tr.enabled=TRUE AND u.enabled=TRUE",id);
        if(result==null)throw BusinessException.conflict("REVIEWER_UNAVAILABLE","负责教师已停用，请联系管理员调整后再申请");return result;
    }
    public Map<String,Object> options(CampusPrincipal actor){
        actor(actor,"STUDENT");var s=student(actor);Map<String,Object> result=new LinkedHashMap<>();
        result.put("className",s.text("class_name"));
        var mentor=s.get("mentor_teacher_id")==null?null:db.optional("SELECT tr.id,tr.name FROM teacher tr JOIN sys_user u ON u.id=tr.user_id WHERE tr.id=? AND tr.enabled=TRUE AND u.enabled=TRUE",s.id("mentor_teacher_id"));
        result.put("campusReviewer",mentor==null?null:CampusStore.view(mentor));
        result.put("courses",CampusStore.views(db.rows("SELECT o.id,o.code,c.name course_name,t.name term_name,tr.name reviewer_name FROM enrollment e JOIN course_offering o ON o.id=e.offering_id JOIN course c ON c.id=o.course_id JOIN term t ON t.id=o.term_id JOIN teacher tr ON tr.id=o.teacher_id JOIN sys_user u ON u.id=tr.user_id LEFT JOIN grade g ON g.enrollment_id=e.id WHERE e.student_id=? AND e.status='ENROLLED' AND o.status IN ('PUBLISHED','CLOSED') AND t.status='ACTIVE' AND g.published_at IS NULL AND tr.enabled=TRUE AND u.enabled=TRUE ORDER BY t.start_date DESC,o.id",s.id("id"))));
        return result;
    }
    private CampusStore.Row course(long student,long offering){
        var row=db.optional("SELECT o.*,t.start_date,t.week_count FROM enrollment e JOIN course_offering o ON o.id=e.offering_id JOIN term t ON t.id=o.term_id LEFT JOIN grade g ON g.enrollment_id=e.id WHERE e.student_id=? AND o.id=? AND e.status='ENROLLED' AND o.status IN ('PUBLISHED','CLOSED') AND t.status='ACTIVE' AND g.published_at IS NULL",student,offering);
        if(row==null)throw BusinessException.conflict("COURSE_NOT_ELIGIBLE","课程不在有效在修范围内，或学期、成绩状态已变化");return row;
    }
    public Map<String,Object> create(CampusPrincipal actor,Map<String,Object> body){
        actor(actor,"STUDENT");db.gate();keys(body,"kind","offeringId","leaveType","startsAt","endsAt","reason","destination");
        var s=student(actor);String kind=choice(body,"kind","COURSE","CAMPUS"),type=choice(body,"leaveType","PERSONAL","SICK","OTHER"),reason=text(body,"reason",1000);
        Instant start=instant(body,"startsAt"),end=instant(body,"endsAt");
        require(!start.isBefore(Instant.now())&&start.isBefore(end),"INVALID_LEAVE_DATES","请假开始时间不能早于当前时间，结束时间须晚于开始时间");
        require(Duration.between(start,end).compareTo(Duration.ofDays(30))<=0,"LEAVE_TOO_LONG","单次请假最长30天，请分段申请");
        Long offering=null;long reviewerId;String destination=null;
        if(kind.equals("COURSE")){
            offering=id(body,"offeringId");var o=course(s.id("id"),offering);reviewerId=o.id("teacher_id");
            var begin=LocalDate.parse(o.get("start_date").toString()).atStartOfDay(ZoneId.of("Asia/Shanghai"));
            require(!start.isBefore(begin.toInstant())&&!end.isAfter(begin.plusWeeks(o.number("week_count")).toInstant()),"OUTSIDE_TERM","课程请假时间须在该学期教学日期范围内");
            require(body.get("destination")==null||body.get("destination").toString().isBlank(),"INVALID_FIELD","课程请假无需填写离校去向");
        }else{
            require(body.get("offeringId")==null||body.get("offeringId").toString().isBlank(),"INVALID_FIELD","离校或跨课程请假无需选择单门课程");
            if(s.get("mentor_teacher_id")==null)throw BusinessException.conflict("REVIEWER_NOT_CONFIGURED","班级尚未配置负责教师，请联系管理员在行政班中设置");
            reviewerId=s.id("mentor_teacher_id");destination=text(body,"destination",200);
        }
        var reviewer=reviewer(reviewerId);
        long overlaps=db.count("SELECT COUNT(*) FROM leave_request WHERE student_id=? AND status IN ('PENDING','APPROVED') AND starts_at<? AND ends_at>? AND (kind='CAMPUS' OR ?='CAMPUS' OR offering_id=?)",s.id("id"),Timestamp.from(end),Timestamp.from(start),kind,offering);
        if(overlaps>0)throw BusinessException.conflict("LEAVE_OVERLAP","该时间范围已有待审批或已批准的相关请假，请先查看或撤回原申请");
        long id=db.insert("INSERT INTO leave_request(student_id,class_id,kind,offering_id,reviewer_id,leave_type,starts_at,ends_at,reason,destination) VALUES(?,?,?,?,?,?,?,?,?,?)",s.id("id"),s.id("class_id"),kind,offering,reviewerId,type,Timestamp.from(start),Timestamp.from(end),reason,destination);
        action(actor,id,"SUBMITTED",null);
        notices.send(reviewer.id("user_id"),"LEAVE_SUBMITTED","LEAVE",id,"有新的请假申请","请假申请 #"+id+" 已提交，请到请假审批查看。");
        return detail(actor,id);
    }
    public Map<String,Object> review(CampusPrincipal actor,long id,Map<String,Object> body){
        actor(actor,"ADMIN","TEACHER");db.gate();keys(body,"version","decision","note");detail(actor,id);
        var row=db.one("SELECT * FROM leave_request WHERE id=? FOR UPDATE",id);CampusStore.version(row,integer(body,"version",0,Long.MAX_VALUE));
        if(!row.text("status").equals("PENDING"))throw BusinessException.conflict("LEAVE_ALREADY_HANDLED","申请已处理，请刷新后查看");
        String decision=choice(body,"decision","APPROVED","REJECTED"),note=text(body,"note",500);
        if(decision.equals("APPROVED")){
            require(row.instant("ends_at").isAfter(Instant.now()),"LEAVE_EXPIRED","请假时间已结束，不能再批准");
            require(db.count("SELECT COUNT(*) FROM student s JOIN sys_user u ON u.id=s.user_id WHERE s.id=? AND s.enabled=TRUE AND u.enabled=TRUE",row.id("student_id"))==1,"STUDENT_DISABLED","学生账号已停用，不能批准");
            if(row.text("kind").equals("COURSE"))course(row.id("student_id"),row.id("offering_id"));
        }
        db.update("UPDATE leave_request SET status=?,reviewed_by=?,reviewed_at=UTC_TIMESTAMP(3),review_note=?,version=version+1 WHERE id=?",decision,actor.id(),note,id);
        action(actor,id,decision,note);
        long studentUser=db.one("SELECT user_id FROM student WHERE id=?",row.id("student_id")).id("user_id");
        notices.send(studentUser,"LEAVE_"+decision,"LEAVE",id,decision.equals("APPROVED")?"请假已批准":"请假未获批准","请假申请 #"+id+" 已处理，请到我的请假查看审批意见。");
        if(actor.role().equals("ADMIN"))notifyReviewer(row,id,"管理员已代办请假","请假申请 #"+id+" 已由管理员处理，请查看审批记录。");
        return detail(actor,id);
    }
    public Map<String,Object> withdraw(CampusPrincipal actor,long id,Map<String,Object> body){
        actor(actor,"STUDENT");db.gate();keys(body,"version");detail(actor,id);
        var row=db.one("SELECT * FROM leave_request WHERE id=? FOR UPDATE",id);CampusStore.version(row,integer(body,"version",0,Long.MAX_VALUE));
        if(!row.text("status").equals("PENDING")&&!(row.text("status").equals("APPROVED")&&row.instant("starts_at").isAfter(Instant.now())))
            throw BusinessException.conflict("LEAVE_NOT_WITHDRAWABLE","仅待审批或尚未开始的已批准申请可撤回");
        db.update("UPDATE leave_request SET status='WITHDRAWN',withdrawn_at=UTC_TIMESTAMP(3),version=version+1 WHERE id=?",id);action(actor,id,"WITHDRAWN",null);
        notifyReviewer(row,id,"请假申请已撤回","请假申请 #"+id+" 已由学生撤回。");
        if(row.get("reviewed_by")!=null&&db.count("SELECT COUNT(*) FROM sys_user WHERE id=? AND role='ADMIN'",row.id("reviewed_by"))==1)
            notices.send(row.id("reviewed_by"),"LEAVE_WITHDRAWN","LEAVE",id,"请假申请已撤回","你代办的请假申请 #"+id+" 已由学生撤回。");
        return detail(actor,id);
    }
    private void action(CampusPrincipal actor,long id,String action,String note){
        db.insert("INSERT INTO leave_action(leave_id,actor_id,action,note) VALUES(?,?,?,?)",id,actor.id(),action,note);
        // Do not copy personal reasons or destinations into general audit/notification feeds.
        audit.record(actor.id(),"LEAVE_"+action,"LEAVE",id,null);
    }
    private void notifyReviewer(CampusStore.Row row,long id,String title,String body){long user=db.one("SELECT user_id FROM teacher WHERE id=?",row.id("reviewer_id")).id("user_id");notices.send(user,"LEAVE_UPDATED","LEAVE",id,title,body);}
}
