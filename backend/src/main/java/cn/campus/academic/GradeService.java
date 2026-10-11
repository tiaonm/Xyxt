package cn.campus.academic;

import cn.campus.auth.CampusPrincipal;
import cn.campus.audit.AuditService;
import cn.campus.common.*;
import cn.campus.notification.NotificationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static cn.campus.academic.Input.require;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class GradeService {
    public record Entry(@NotNull @Positive Long enrollmentId,
                        @DecimalMin("0") @DecimalMax("100") @Digits(integer=3,fraction=1) BigDecimal score,
                        @NotNull @PositiveOrZero Long version) {}
    public record Batch(@NotNull @Size(min=1,max=100) List<@NotNull @Valid Entry> entries) {}
    public record Correction(@NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer=3,fraction=1) BigDecimal score,
                             @NotNull @PositiveOrZero Long version,@NotBlank @Size(max=500)String reason) {}
    private final CampusStore db;
    private final OfferingService offerings;
    private final EnrollmentService enrollments;
    private final NotificationService notices;
    private final AuditService audit;
    private final GradeReadCache cache;
    private final ReadModelVersion readVersion;
    public GradeService(CampusStore db,OfferingService offerings,EnrollmentService enrollments,NotificationService notices,AuditService audit,GradeReadCache cache,ReadModelVersion readVersion){this.db=db;this.offerings=offerings;this.enrollments=enrollments;this.notices=notices;this.audit=audit;this.cache=cache;this.readVersion=readVersion;}
    private CampusStore.Row writable(CampusPrincipal actor,long offering) {
        db.lockOffering(offering);
        var o=offerings.teacherOffering(actor,offering); var term=db.one("SELECT * FROM term WHERE id=?",o.id("term_id"));
        OfferingService.ensureMutable(term);
        require(term.text("status").equals("ACTIVE") && Set.of("PUBLISHED","CLOSED").contains(o.text("status")),"GRADING_UNAVAILABLE","该开课班当前不能录入成绩");
        if(Instant.now().isBefore(term.instant("grading_start"))) throw BusinessException.conflict("GRADING_NOT_STARTED","尚未到成绩录入时间");
        return o;
    }
    public Object list(CampusPrincipal actor,long offering,int page,int size) {
        offerings.teacherOffering(actor,offering);
        return db.page("SELECT e.id enrollment_id,s.student_no,s.name,g.id grade_id,g.score,g.published_at,COALESCE(g.version,0) version FROM enrollment e JOIN student s ON s.id=e.student_id LEFT JOIN grade g ON g.enrollment_id=e.id WHERE e.offering_id=? AND e.status='ENROLLED' ORDER BY s.student_no",List.of(offering),page,size);
    }
    public Object save(CampusPrincipal actor,long offering,Batch batch) {
        db.sharedGate(); writable(actor,offering);
        require(batch.entries()!=null&&!batch.entries().isEmpty()&&batch.entries().size()<=100,"INVALID_BATCH","每批必须包含1至100条成绩");
        Set<Long> ids=new HashSet<>(); List<ApiError.FieldError> errors=new ArrayList<>(); List<CampusStore.Row> old=new ArrayList<>();
        for(int i=0;i<batch.entries().size();i++) {
            var entry=batch.entries().get(i);String field="entries["+i+"]";
            if(entry==null || entry.enrollmentId()==null || !ids.add(entry.enrollmentId())) {
                errors.add(new ApiError.FieldError(field,"修读记录不能为空或重复"));old.add(null);continue;
            }
            if(db.count("SELECT COUNT(*) FROM enrollment WHERE id=? AND offering_id=? AND status='ENROLLED'",entry.enrollmentId(),offering)==0)
                throw new BusinessException(404,"NOT_FOUND","批次中有不可访问的修读记录",List.of(new ApiError.FieldError(field+".enrollmentId","记录不存在或不属于当前开课班")));
            var grade=db.optional("SELECT * FROM grade WHERE enrollment_id=?",entry.enrollmentId());old.add(grade);
            if(entry.score()!=null && (entry.score().scale()>1 || entry.score().signum()<0 || entry.score().compareTo(new BigDecimal("100"))>0))errors.add(new ApiError.FieldError(field+".score","成绩须为0至100，最多一位小数"));
            if(entry.version()==null || entry.version()!=(grade==null?0:grade.id("version"))) errors.add(new ApiError.FieldError(field+".version","数据已更新，请刷新"));
            if(grade!=null&&grade.get("published_at")!=null)errors.add(new ApiError.FieldError(field,"已发布成绩请使用更正功能并填写原因"));
        }
        if(!errors.isEmpty()) throw new BusinessException(409,"GRADE_BATCH_CONFLICT","整批未保存，请检查标记条目",errors);
        List<Map<String,Object>> saved=new ArrayList<>();
        for(int i=0;i<batch.entries().size();i++) {
            var e=batch.entries().get(i);var grade=old.get(i);long id;
            if(grade==null)id=db.insert("INSERT INTO grade(enrollment_id,score,updated_by,version) VALUES(?,?,?,1)",e.enrollmentId(),e.score(),actor.id());
            else {id=grade.id("id");db.update("UPDATE grade SET score=?,updated_by=?,version=version+1 WHERE id=?",e.score(),actor.id(),id);}
            audit.record(actor.id(),"GRADE_DRAFT_SAVED","GRADE",id,null);saved.add(CampusStore.view(db.one("SELECT * FROM grade WHERE id=?",id)));
        }
        return saved;
    }
    public Object publish(CampusPrincipal actor,long offering) {
        db.sharedGate();var o=writable(actor,offering);
        var records=db.rows("SELECT e.id enrollment_id,s.user_id,g.id grade_id,g.score,g.published_at FROM enrollment e JOIN student s ON s.id=e.student_id LEFT JOIN grade g ON g.enrollment_id=e.id WHERE e.offering_id=? AND e.status='ENROLLED'",offering);
        require(!records.isEmpty(),"NO_ENROLLMENTS","没有有效修读记录");
        long missing=records.stream().filter(r->r.get("score")==null).count();
        if(missing>0)throw BusinessException.conflict("GRADES_INCOMPLETE","还有"+missing+"名学生未录入成绩");
        int published=0;
        for(var r:records)if(r.get("published_at")==null){
            db.update("UPDATE grade SET published_at=UTC_TIMESTAMP(3),updated_by=?,version=version+1 WHERE id=?",actor.id(),r.id("grade_id"));
            notices.send(r.id("user_id"),"GRADE_PUBLISHED","GRADE",r.id("grade_id"),"成绩已发布",o.text("code")+"的成绩已发布，请前往成绩页面查看。");published++;
        }
        if(published>0)audit.record(actor.id(),"GRADES_PUBLISHED","OFFERING",offering,null);
        return Map.of("publishedCount",published);
    }
    public Object correct(CampusPrincipal actor,long offering,long gradeId,Correction body) {
        db.sharedGate();var o=writable(actor,offering);
        var g=db.one("SELECT g.*,s.user_id FROM grade g JOIN enrollment e ON e.id=g.enrollment_id JOIN student s ON s.id=e.student_id WHERE g.id=? AND e.offering_id=? AND e.status='ENROLLED'",gradeId,offering);
        CampusStore.version(g,body.version());
        require(g.get("published_at")!=null,"GRADE_NOT_PUBLISHED","草稿成绩请使用录入功能");
        require(body.reason()!=null&&!body.reason().isBlank()&&body.reason().length()<=500,"REASON_REQUIRED","成绩更正必须填写原因");
        require(body.score()!=null&&body.score().scale()<=1&&body.score().signum()>=0&&body.score().compareTo(new BigDecimal("100"))<=0,"INVALID_SCORE","成绩须为0至100，最多一位小数");
        if(g.decimal("score").compareTo(body.score())==0)return Map.of("grade",CampusStore.view(g),"largeChange",false);
        db.update("INSERT INTO grade_change(grade_id,before_score,after_score,reason,actor_id) VALUES(?,?,?,?,?)",gradeId,g.get("score"),body.score(),body.reason().trim(),actor.id());
        db.update("UPDATE grade SET score=?,updated_by=?,version=version+1 WHERE id=?",body.score(),actor.id(),gradeId);
        db.update("INSERT INTO audit_log(actor_id,event_type,entity_type,entity_id,before_data,after_data,reason) VALUES(?,'GRADE_CORRECTED','GRADE',?,JSON_OBJECT('score',?,'version',?),JSON_OBJECT('score',?,'version',?),?)",actor.id(),gradeId,g.get("score"),g.id("version"),body.score(),g.id("version")+1,body.reason().trim());
        notices.send(g.id("user_id"),"GRADE_CORRECTED","GRADE",gradeId,"成绩已更正",o.text("code")+"："+g.decimal("score")+" → "+body.score()+"；原因："+body.reason().trim());
        return Map.of("grade",CampusStore.view(db.one("SELECT * FROM grade WHERE id=?",gradeId)),"largeChange",g.decimal("score").subtract(body.score()).abs().compareTo(new BigDecimal("20"))>=0);
    }
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public Object studentGrades(CampusPrincipal actor,Long termId,int page,int size) {
        long generation=readVersion.current();
        // Recheck the current student/identity on every request, including cache hits.
        long student=enrollments.student(actor).id("id");
        var args=new ArrayList<Object>();args.add(student);if(termId!=null)args.add(termId);
        return cache.get(new GradeReadCache.Key(student,termId,page,size,generation),()->db.page("SELECT g.id,g.score,g.published_at,o.course_id,o.term_id,o.code offering_code,c.name course_name,t.name term_name,o.credit_snapshot,o.category_snapshot,t.pass_score,(g.score>=t.pass_score) passed FROM grade g JOIN enrollment e ON e.id=g.enrollment_id JOIN course_offering o ON o.id=e.offering_id JOIN course c ON c.id=o.course_id JOIN term t ON t.id=o.term_id WHERE e.student_id=? AND e.status='ENROLLED' AND g.published_at IS NOT NULL"+(termId==null?"":" AND o.term_id=?")+" ORDER BY t.start_date DESC,g.id",args,page,size));
    }
    public Object statistics(CampusPrincipal actor,long offering) {
        if(actor.role().equals("TEACHER"))offerings.teacherOffering(actor,offering);
        else db.one("SELECT id FROM course_offering WHERE id=?",offering);
        var r=db.one("SELECT COUNT(*) total_count,COUNT(g.published_at) published_count,AVG(CASE WHEN g.published_at IS NOT NULL THEN g.score END) average_score,100.0*SUM(CASE WHEN g.published_at IS NOT NULL AND g.score>=t.pass_score THEN 1 ELSE 0 END)/NULLIF(COUNT(g.published_at),0) pass_rate FROM enrollment e JOIN course_offering o ON o.id=e.offering_id JOIN term t ON t.id=o.term_id LEFT JOIN grade g ON g.enrollment_id=e.id WHERE e.offering_id=? AND e.status='ENROLLED'",offering);
        var result=CampusStore.view(r);result.put("unpublishedCount",r.id("total_count")-r.id("published_count"));
        List<Map<String,Object>> bins=new ArrayList<>();int[] cut={0,60,70,80,90,101};
        for(int i=0;i<5;i++)bins.add(Map.of("label",i==4?"90–100":cut[i]+"–<"+cut[i+1],"count",db.count("SELECT COUNT(*) FROM grade g JOIN enrollment e ON e.id=g.enrollment_id WHERE e.offering_id=? AND e.status='ENROLLED' AND g.published_at IS NOT NULL AND g.score>=? AND g.score<?",offering,cut[i],cut[i+1])));
        result.put("distribution",bins);return result;
    }
    public Object changes(CampusPrincipal actor,long offering,long grade,int page,int size){offerings.teacherOffering(actor,offering);db.one("SELECT g.id FROM grade g JOIN enrollment e ON e.id=g.enrollment_id WHERE g.id=? AND e.offering_id=?",grade,offering);return db.page("SELECT * FROM grade_change WHERE grade_id=? ORDER BY id DESC",List.of(grade),page,size);}
}
