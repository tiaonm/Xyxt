package cn.campus.insight;

import cn.campus.academic.*;
import cn.campus.auth.CampusPrincipal;
import cn.campus.audit.AuditService;
import java.math.*;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class InsightService {
    public static final String RULE_VERSION="campus-rules-1.0";
    private final CampusStore db; private final EnrollmentService eligibility;
    private final OfferingService offerings; private final AuditService audit;
    public InsightService(CampusStore db,EnrollmentService eligibility,OfferingService offerings,AuditService audit){this.db=db;this.eligibility=eligibility;this.offerings=offerings;this.audit=audit;}
    public Map<String,Object> interests(CampusPrincipal actor){
        var s=eligibility.student(actor);
        return Map.of("version",s.id("version"),"ids",db.rows("SELECT tag_id FROM student_interest WHERE student_id=? ORDER BY tag_id",s.id("id")).stream().map(r->String.valueOf(r.id("tag_id"))).toList());
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,Object> interests(CampusPrincipal actor,long version,List<Long> ids){
        db.gate();var s=eligibility.student(actor);CampusStore.version(s,version);Input.ids(ids);
        for(long id:ids)db.one("SELECT id FROM interest_tag WHERE id=?",id);
        db.update("DELETE FROM student_interest WHERE student_id=?",s.id("id"));
        for(long id:ids)db.update("INSERT INTO student_interest(student_id,tag_id) VALUES(?,?)",s.id("id"),id);
        db.update("UPDATE student SET version=version+1 WHERE id=?",s.id("id"));audit.record(actor.id(),"INTERESTS_UPDATED","STUDENT",s.id("id"),null);return interests(actor);
    }
    public Map<String,Object> insights(CampusPrincipal actor){
        var student=eligibility.student(actor);long id=student.id("id");
        var published=db.rows("SELECT g.id grade_id,g.score,g.published_at,e.id enrollment_id,o.course_id,c.name course_name,o.credit_snapshot,o.category_snapshot,t.name term_name,t.pass_score FROM enrollment e JOIN course_offering o ON o.id=e.offering_id JOIN course c ON c.id=o.course_id JOIN term t ON t.id=o.term_id JOIN grade g ON g.enrollment_id=e.id WHERE e.student_id=? AND e.status='ENROLLED' AND g.published_at IS NOT NULL ORDER BY t.start_date,e.enrolled_at,e.id",id);
        Map<Long,CampusStore.Row> passed=new LinkedHashMap<>();
        for(var r:published)if(r.decimal("score").compareTo(r.decimal("pass_score"))>=0)passed.putIfAbsent(r.id("course_id"),r);
        BigDecimal earned=BigDecimal.ZERO,elective=BigDecimal.ZERO;
        for(var r:passed.values()){earned=earned.add(r.decimal("credit_snapshot"));if(r.text("category_snapshot").equals("ELECTIVE"))elective=elective.add(r.decimal("credit_snapshot"));}
        var plan=db.optional("SELECT * FROM curriculum_plan WHERE major_id=? AND entry_year=?",student.id("major_id"),student.id("entry_year"));
        var pending=db.one("SELECT COALESCE(SUM(o.credit_snapshot),0) credits,COUNT(*) course_count FROM enrollment e JOIN course_offering o ON o.id=e.offering_id LEFT JOIN grade g ON g.enrollment_id=e.id WHERE e.student_id=? AND e.status='ENROLLED' AND g.published_at IS NULL",id);
        List<Map<String,Object>> failed=new ArrayList<>();
        for(var r:published)if(r.decimal("score").compareTo(r.decimal("pass_score"))<0){var item=CampusStore.view(r);item.put("coursePassed",passed.containsKey(r.id("course_id")));failed.add(item);}
        Map<String,Object> result=new LinkedHashMap<>();
        result.put("ruleVersion",RULE_VERSION);result.put("earnedCredits",earned);result.put("earnedElectiveCredits",elective);
        result.put("earnedCourseCount",passed.size());result.put("inProgressCredits",pending.decimal("credits"));result.put("inProgressCourseCount",pending.id("course_count"));
        result.put("targetConfigured",plan!=null);result.put("electiveTarget",plan==null?null:plan.decimal("elective_credit_target"));
        result.put("remainingElectiveCredits",plan==null?null:plan.decimal("elective_credit_target").subtract(elective).max(BigDecimal.ZERO));
        result.put("planMessage",plan==null?"尚未配置学分目标，请联系教务老师。":"选修学分按培养计划核对，进度不代表毕业资格判定。");
        result.put("failedAttempts",failed);result.put("earnedCourses",CampusStore.views(new ArrayList<>(passed.values())));
        result.put("unreadCount",db.count("SELECT COUNT(*) FROM notification WHERE recipient_id=? AND read_at IS NULL",actor.id()));
        result.put("creditRule","只计有效修读的已发布及格成绩；同课程按学期开始日、选课时间、修读编号排序，取首次通过记录的学分与性质快照，重修不重复计入。");return result;
    }
    public record Component(String key,String label,BigDecimal score,int maxScore,String explanation){}
    public Map<String,Object> recommendations(CampusPrincipal actor,long termId,int page,int pageSize){
        Input.require(page>=1&&page<=1000000&&pageSize>=1&&pageSize<=100,"INVALID_PAGINATION","每页最多100条");
        var student=eligibility.student(actor);var term=db.one("SELECT * FROM term WHERE id=?",termId);Instant now=Instant.now();
        Set<Long> interests=new HashSet<>(db.rows("SELECT tag_id FROM student_interest WHERE student_id=?",student.id("id")).stream().map(r->r.id("tag_id")).toList());
        var progress=insights(actor);boolean planNeeded=Boolean.TRUE.equals(progress.get("targetConfigured"))&&((BigDecimal)progress.get("remainingElectiveCredits")).signum()>0;
        List<Map<String,Object>> candidates=new ArrayList<>();
        for(var o:db.rows("SELECT o.*,c.code course_code FROM course_offering o JOIN course c ON c.id=o.course_id WHERE o.term_id=? AND o.status='PUBLISHED'",termId)){
            if(!eligibility.reasons(student,o,term,now).isEmpty())continue;
            boolean major=db.count("SELECT COUNT(*) FROM offering_major WHERE offering_id=?",o.id("id"))>0;
            boolean year=db.count("SELECT COUNT(*) FROM offering_entry_year WHERE offering_id=?",o.id("id"))>0;
            var tags=db.rows("SELECT t.id,t.name FROM course_tag c JOIN interest_tag t ON t.id=c.tag_id WHERE c.course_id=? ORDER BY t.id",o.id("course_id"));
            var matched=tags.stream().filter(t->interests.contains(t.id("id"))).toList();
            BigDecimal interestScore=interests.isEmpty()?BigDecimal.ZERO:BigDecimal.valueOf(30L*matched.size()).divide(BigDecimal.valueOf(interests.size()),2,RoundingMode.HALF_UP);
            boolean credit=planNeeded&&o.text("category_snapshot").equals("ELECTIVE");
            List<Component> scores=List.of(
                new Component("major","专业匹配",BigDecimal.valueOf(major?30:15),30,major?"课程面向你的专业":"课程不限专业，按基础匹配计15分"),
                new Component("year","年级匹配",BigDecimal.valueOf(year?20:10),20,year?"课程面向你的入学年级":"课程不限年级，按基础匹配计10分"),
                new Component("interest","兴趣匹配",interestScore,30,interests.isEmpty()?"尚未选择兴趣标签，此项为0分":"匹配"+matched.size()+"/"+interests.size()+"个兴趣：30 × "+matched.size()+" ÷ "+interests.size()),
                new Component("plan","学分计划",BigDecimal.valueOf(credit?20:0),20,credit?"属于选修课，且培养计划选修学分尚未完成":!Boolean.TRUE.equals(progress.get("targetConfigured"))?"尚未配置培养计划，此项为0分":"当前课程不产生学分计划加分"));
            var item=offerings.detail(o.id("id"));item.put("courseCode",o.text("course_code"));item.put("scores",scores);item.put("score",scores.stream().map(Component::score).reduce(BigDecimal.ZERO,BigDecimal::add));item.put("tags",CampusStore.views(tags));item.put("eligible",true);item.put("reasons",List.of());candidates.add(item);
        }
        candidates.sort(Comparator.<Map<String,Object>,BigDecimal>comparing(r->(BigDecimal)r.get("score")).reversed().thenComparing(r->r.get("courseCode").toString()).thenComparing(r->r.get("code").toString()));
        int from=Math.min((page-1)*pageSize,candidates.size()),to=Math.min(from+pageSize,candidates.size());
        return Map.of("items",candidates.subList(from,to),"page",page,"pageSize",pageSize,"total",candidates.size(),"ruleVersion",RULE_VERSION,"generatedAt",now.toString(),"interestCount",interests.size());
    }
}
