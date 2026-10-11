# 数据库设计

数据库使用 MySQL、InnoDB 和 utf8mb4。主键使用 BIGINT，接口将 ID 序列化为十进制字符串，避免浏览器数值精度问题。时间字段采用 DATETIME(3)，约定按 UTC 存储，界面转换为 Asia/Shanghai。所有业务日期比较由服务端执行。

## 表与约束

| 表 | 关键字段 | 关键约束 |
| --- | --- | --- |
| sys_user | username、password_hash、role、enabled、credential_version、must_change_password | username 唯一，角色限定 ADMIN TEACHER STUDENT |
| major | code、name、enabled | code 唯一 |
| school_class | code、name、major_id、entry_year、enabled、mentor_teacher_id | code 唯一，专业外键，可空的班级负责教师外键 |
| leave_request | student_id、class_id、kind、offering_id、reviewer_id、leave_type、starts_at、ends_at、reason、destination、status、reviewed_by、review_note、version | 学生、班级、开课班、教师、审批账号外键；方式与开课班/去向组合、起止时间及状态约束 |
| leave_action | leave_id、actor_id、action、note、created_at | 申请和操作者外键；记录提交、批准、驳回、撤回，禁止物理删除历史 |
| student | user_id、student_no、name、class_id、enabled | user_id 与 student_no 分别唯一 |
| teacher | user_id、teacher_no、name、enabled | user_id 与 teacher_no 分别唯一 |
| term | code、name、start_date、week_count、selection_start、selection_end、drop_end、grading_start、credit_limit、pass_score、status、version | code 唯一，日期顺序及数值约束 |
| period_definition | term_id、period_no、start_time、end_time | term_id 与 period_no 唯一，每节起止合法 |
| curriculum_plan | major_id、entry_year、elective_credit_target | major_id 与 entry_year 唯一，目标非负 |
| course | code、name、description、credits、category、enabled | code 唯一，学分正数，category 为 REQUIRED 或 ELECTIVE |
| course_prerequisite | course_id、prerequisite_course_id | 组合主键，禁止自引用，服务层拒绝环 |
| interest_tag | code、name | code 与 name 分别唯一 |
| course_tag | course_id、tag_id | 组合主键 |
| student_interest | student_id、tag_id | 组合主键 |
| course_offering | code、course_id、term_id、teacher_id、capacity、credit_snapshot、category_snapshot、status、version | code 唯一，容量正数 |
| offering_major | offering_id、major_id | 组合主键，无记录表示不限专业 |
| offering_entry_year | offering_id、entry_year | 组合主键，无记录表示不限入学年级 |
| offering_prerequisite | offering_id、prerequisite_course_id | 组合主键，保存发布时先修要求快照 |
| offering_slot | offering_id、weekday、start_period、end_period、classroom | 星期 1 至 7，节次在学期定义内 |
| offering_slot_week | slot_id、week_no | 组合主键，周次在对应学期范围内 |
| enrollment | student_id、offering_id、status、enrolled_at、dropped_at、version | student_id 与 offering_id 唯一 |
| grade | enrollment_id、score、published_at、version、updated_by | enrollment_id 唯一，score 为 DECIMAL(4,1)，允许空值或 0 至 100 |
| grade_change | grade_id、before_score、after_score、reason、actor_id、created_at | 仅追加，修改原因必填 |
| notification | recipient_id、event_type、entity_type、entity_id、title、body、read_at、created_at | 接收者外键，已读时间可空 |
| audit_log | actor_id、event_type、entity_type、entity_id、before_data、after_data、reason、created_at | 仅追加，不保存认证秘密 |

具有编辑行为的主表补充 created_at、updated_at；需要防覆盖的表补充 version。外键默认限制删除，关联历史数据的业务对象使用 enabled 或状态归档。连接表在安全的主记录草稿编辑中可按事务替换。

## 关系图

```mermaid
erDiagram
    SYS_USER ||--o| STUDENT : identifies
    SYS_USER ||--o| TEACHER : identifies
    MAJOR ||--o{ SCHOOL_CLASS : contains
    SCHOOL_CLASS ||--o{ STUDENT : contains
    MAJOR ||--o{ CURRICULUM_PLAN : defines
    TERM ||--o{ COURSE_OFFERING : schedules
    COURSE ||--o{ COURSE_OFFERING : offered_as
    TEACHER ||--o{ COURSE_OFFERING : teaches
    COURSE_OFFERING ||--o{ OFFERING_SLOT : has
    OFFERING_SLOT ||--|{ OFFERING_SLOT_WEEK : occurs_in
    STUDENT ||--o{ ENROLLMENT : takes
    COURSE_OFFERING ||--o{ ENROLLMENT : contains
    ENROLLMENT ||--o| GRADE : receives
    GRADE ||--o{ GRADE_CHANGE : records
    SYS_USER ||--o{ NOTIFICATION : receives
    SYS_USER ||--o{ AUDIT_LOG : performs
```

SYS_USER 与学生或教师档案的角色一致性由账号创建服务事务保证。ADMIN 不需要学生或教师档案；不提供会导致已关联档案失配的直接角色修改接口。

## 关键建模决策

行政班与开课班不同。学生属于一个行政班，但同一开课班允许不同班级的学生选修。选课资格通过专业与入学年份范围控制，不把行政班字段放入唯一选课约束。

课程定义描述通用课程；开课班代表某学期由特定教师讲授的一个实例，记录容量、资格和时间。课程学分与性质在开课时复制为快照，避免课程资料修改影响历史成绩和学分统计。

同学期同课程重复选修是跨开课班约束，不能仅靠 student_id 与 offering_id 唯一索引解决。服务层在取得统一教务写锁及学期锁后，查询该学生当学期同课程的有效修读记录并拒绝重复；唯一索引补充防止同一开课班重复插入。

V2 迁移增加 academic_write_lock 单行技术表，记录 id 固定为 1，不属于上述 24 张业务表；同时为专业、行政班、学生、教师、课程、培养计划和兴趣标签增加 version。数据库还保留 Flyway 自身的迁移历史表。已有数据和 V1 迁移内容不改写。锁策略与取舍见架构文档。

V3 增加 auth_login_guard 技术表，按来源和账号的 SHA-256 键记录计数窗口、尝试次数、锁定到期与更新时间，不存密码。业务表仍为 24 张。V3 同时一次性要求所有已有账号改密并递增凭据版本；不修改账号 ID 或教务数据。

周次采用显式关系表，避免字符串拆分和单双周边界误判。课程发布前要求至少一个合法时段，每个时段至少一个合法周次，同一开课班自身的时段也不能重复重叠。

成绩与修读记录一对一。未录入可以没有 grade 记录或 score 为 NULL，对外统一返回未录入；发布状态以 published_at 是否为空判断。空分数禁止发布。退课发生于成绩录入开始前，避免“已有成绩又退课”的模糊状态。

## 索引与查询

- enrollment：唯一 student_id + offering_id；offering_id + status；student_id + status。
- course_offering：term_id + status；teacher_id + term_id；course_id + term_id。
- student：class_id、student_no 唯一索引；姓名采用普通条件查询，首版不使用外部搜索服务。
- grade：enrollment_id 唯一索引；published_at 依据实际查询计划决定是否增加索引。
- notification：recipient_id + read_at + created_at。
- audit_log：entity_type + entity_id + created_at；actor_id + created_at。

所有列表分页，排序字段白名单。统计接口使用显式条件与聚合，避免把全校数据拉到浏览器计算。

## 演示数据

演示种子数据只包含虚构人员、课程和成绩：至少 1 名管理员、3 名教师、12 名学生、2 个专业、3 个行政班、1 个历史学期和 1 个当前学期，以及 8 门以上课程。

场景覆盖：尚有名额、最后一个名额、已满、时间冲突、不同周次不冲突、有先修要求、选课尚未开放、已截止、历史不及格、重修通过、已发布成绩与成绩草稿。

正式迁移只创建结构和必要字典。演示数据通过显式 demo 配置或独立脚本导入，不在正式环境自动插入。数据库名与演示标识校验通过后才允许重置演示数据。
