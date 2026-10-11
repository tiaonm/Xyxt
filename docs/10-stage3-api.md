# 第三阶段接口使用说明

本文件记录第三阶段核心业务接口，前缀为 `/api`。第四阶段已提供独立前端和推荐、insights、学生兴趣设置接口，新增内容见 12-stage4-frontend.md；完整接口列表见 04-api-contract.md。

## 会话与响应

先 GET `/auth/csrf` 保存会话 Cookie；POST `/auth/login` 时发送返回的令牌请求头；登录后再次 GET `/auth/csrf` 更新令牌。后续写请求带 Cookie 和 `X-CSRF-TOKEN`。首次登录必须经 PUT `/auth/password` 修改初始密码，然后重新登录。

成功响应 `{ "data": ... }`，列表为 `{ "data": { "items": [], "page": 1, "pageSize": 20, "total": 0 } }`。ID 为十进制字符串；version 为数字；日期为 YYYY-MM-DD；时间点需含时区，响应统一为 UTC、以 Z 结尾。节次时刻为当地课表钟表时间 HH:mm:ss，与时间点不同。

请求参数错误或配置不合法返回 400；角色无权限 403；不存在或无记录权限 404；选课资格、成绩版本等运行时冲突 409。错误包含 code、message、fieldErrors、requestId。批量成绩的 fieldErrors 使用 `entries[索引].字段`，索引从 0 开始。分页 page≥1，pageSize 为 1–100，默认 20。

## 基础资料

下表路径均以 `/admin/` 开头，提供 GET 列表/详情、POST 新建、PUT 整体更新。PUT 必须携带最新 version；不是局部 PATCH。enabled 未传时按 true 处理，前端应提交当前值。

| 资源 | 必填或常用字段 | 查询与限制 |
| --- | --- | --- |
| majors | code、name、enabled | code≤32、name≤100 |
| classes | code、name、majorId、entryYear、enabled | entryYear=2000–2200；有学生时禁止直接改专业/入学年 |
| students 新建 | username、password、name、studentNo、classId | 同事务创建学生账号；新账号强制改密 |
| teachers 新建 | username、password、name、teacherNo | 同事务创建教师账号 |
| students 更新 | name、studentNo、classId、enabled、version | 不在此修改账号名或密码 |
| teachers 更新 | name、teacherNo、enabled、version | 工号/学号≤32，姓名≤80 |
| courses | code、name、credits、category、description、enabled | category=REQUIRED/ELECTIVE；credits=0.5–99.5，以0.5递增；description可省略 |
| curriculum-plans | majorId、entryYear、electiveCreditTarget | 同专业入学年唯一；目标0–999.5，以0.5递增 |
| interest-tags | code、name | name≤80，编号和名称均唯一；没有enabled字段 |

列表支持 query；学生另支持 classId。人员只停用，不物理删除；删除其他对象调用 `DELETE /admin/{resource}/{id}?version=...`，关联记录受外键保护。用户状态接口同时更新档案状态和版本；档案状态变化也同步账号及会话失效版本。

课程先修和标签使用 PUT `/admin/courses/{id}/prerequisites`、PUT `/admin/courses/{id}/tags`：

```json
{ "version": 0, "ids": ["21", "22"] }
```

ids 最多 100 项，不允许重复；空数组表示清空。先修不允许自引用或循环。两种更新均递增课程 version，因此连续修改必须使用新版本。GET 相同路径可查询当前设置。

## 学期与节次

POST `/admin/terms` 示例（ID 和日期仅作说明，使用时按实际安排替换）：

```json
{
  "code": "2026-A", "name": "2026学年第一学期",
  "startDate": "2026-09-07", "weekCount": 18,
  "selectionStart": "2026-09-01T08:00:00+08:00",
  "selectionEnd": "2026-09-06T20:00:00+08:00",
  "dropEnd": "2026-09-14T20:00:00+08:00",
  "gradingStart": "2027-01-01T08:00:00+08:00",
  "creditLimit": 30, "passScore": 60, "status": "PLANNED"
}
```

新学期必须从 PLANNED 开始；PUT 同一学期的完整字段及 version，将 status 改为 ACTIVE 即启用。ARCHIVED 只可由 ACTIVE 转入，所有有效修读须已有发布成绩；归档后不可修改教学安排、窗口和成绩。

时间顺序必须满足 selectionStart < selectionEnd ≤ dropEnd ≤ gradingStart。选退课窗口左闭右开，达到截止时刻即拒绝；录分从 gradingStart 起允许。已有发布课程后，不得改变教学周定义、学分上限或及格线；已有成绩后不能重新开放退课或推迟录分起点。

PUT `/admin/terms/{id}/periods`：

```json
{
  "version": 0,
  "periods": [
    { "periodNo": 1, "startTime": "08:00:00", "endTime": "08:45:00" },
    { "periodNo": 2, "startTime": "08:55:00", "endTime": "09:40:00" }
  ]
}
```

节次定义 1–24 项，序号、时刻不能重复或交叉。修改递增学期 version。已有发布课程后不能替换节次定义。GET `/me/terms` 提供启用/归档学期字典，GET `/admin/terms` 提供全部状态。

## 开课班与调课

POST `/admin/offerings`：

```json
{
  "code": "CS101-2026-A-01", "courseId": "10", "termId": "2", "teacherId": "3",
  "capacity": 40, "majorIds": ["1"], "entryYears": [2026],
  "slots": [
    { "weekday": 1, "startPeriod": 1, "endPeriod": 2,
      "classroom": "教学楼A101", "weeks": [1, 2, 3, 4, 5, 6] }
  ]
}
```

容量 1–10000；空 majorIds/entryYears 表示不限；星期为 1–7（周一至周日），周次必须落在学期范围，所有使用节次必须先定义。最多 20 个时段、每段最多 53 个不重复周次。没有时段可保存草稿，不能发布。

编辑使用 PUT 同一路径加 `/{id}`，提交完整字段及 version。courseId、termId 创建后不可改，必要时删除草稿重建。已发布的范围与资格快照冻结；容量不能低于有效人数。调整教师、教室或时间须通过教师、教室及已选学生冲突检查，失败整体回滚。成功调课通知有效学生及教师；移交教师时原教师也收到通知，并失去后续访问权限。

POST `/admin/offerings/{id}/publish`、`/close` 请求 `{ "version": 0 }`；`/cancel` 请求 `{ "version": 1, "reason": "调整教学计划" }`。发布仅用于草稿；关闭停止新增选课，仍可在期限内退课；取消要求原因且不得存在已发布成绩。重复状态请求不重复通知或审计。

发布时复制课程学分、性质和先修清单。随后修改课程资料只影响以后的发布，不改变已有开课班快照。

## 选课、退课和课表

GET `/student/offerings?termId=2&query=计算机&page=1&pageSize=20` 返回范围内已发布/关闭课程，含 remaining、slots、eligible、reasons；详情地址 `/student/offerings/{id}`。尚有名额并不保证最终提交成功，服务端会在提交事务里重新判断所有条件。

POST `/student/enrollments` 请求 `{ "offeringId": "9" }`。成功返回修读记录及 replayed；已选同一开课班的重复请求 replayed=true。相同学期同一课程的另一开课班仍被拒绝。

校验顺序包括学期启用、选课窗口、开课班状态、基础资料启用、专业/年级、名额、同课程重复、学分上限、先修和周次时间冲突。先修只接受开始日期早于当前学期、已发布且达到历史学期及格线的成绩。空分数、草稿、当前学期成绩均不能作为先修通过依据。

POST `/student/enrollments/{id}/drop` 无请求体。退课保留记录，重选复用记录但重新检查资格；历次变化保留在审计。已退状态重试不重复释放名额或发通知。学生修改他人修读 ID 返回 404。

GET `/student/enrollments?termId=2` 分页查询本人修读及退课记录。GET `/student/timetable?termId=2&week=1` 返回学期、节次和指定周有效课程；不传 week 返回全学期时段。教师对应 `/teacher/timetable`，只展示自己的已发布/关闭开课班。

## 成绩、统计与通知

GET `/teacher/offerings/{id}/grades` 返回有效学生名单、enrollmentId、gradeId、score、publishedAt、version。没有成绩行时 gradeId=null、version=0。PUT 同一路径原子保存 1–100 条：

```json
{
  "entries": [
    { "enrollmentId": "11", "score": 0, "version": 0 },
    { "enrollmentId": "12", "score": null, "version": 0 },
    { "enrollmentId": "13", "score": 89.5, "version": 0 }
  ]
}
```

score 允许 null 或 0–100，最多一位小数。0 是有效成绩，null 是未录入。首次建立成绩行时 version=1，以后保存递增；不能持续发送 0。批次中的重复、越权、已发布或版本过期记录会使整批不保存，并标出条目。

POST `/teacher/offerings/{id}/grades/publish` 无请求体。所有有效学生必须已录分；缺少时返回数量。成功给每位学生发送通知，重复发布 publishedCount=0。学生 GET `/student/grades?termId=2` 只能看到本人已发布成绩。

PUT `/teacher/offerings/{id}/grades/{gradeId}` 更正已发布成绩：

```json
{ "score": 91.5, "version": 2, "reason": "核对试卷后更正累计分数" }
```

保留原分数、新分数、原因和操作者，更新版本并通知学生。分差绝对值≥20 返回 largeChange=true，供后续页面提示；这不代表已接入模型。无变化的更正不生成新记录。草稿批量接口不能修改已发布成绩；归档学期不可录分或更正。

GET `/teacher/offerings/{id}/grade-statistics` 返回 totalCount、publishedCount、unpublishedCount、averageScore、passRate（百分数）和固定分段 distribution。均分、及格率只计算有效修读的已发布成绩；没有数据时为 null。管理员对应 `/admin/offerings/{id}/grade-statistics`。

GET `/admin/grades` 可按 termId、offeringId、studentId 查询；GET `/admin/dashboard?termId=2` 返回启用人员、课程、发布/关闭开课班、有效修读及未发布成绩数量；省略 termId 时业务数量跨全部学期。GET `/admin/audit-logs?eventType=GRADE_CORRECTED` 为只读分页审计。

通知入口 `/notifications`、`/notifications/unread-count`、`/notifications/{id}/read`、`/notifications/read-all` 均只作用于当前账号。批量已读先捕获现有最大通知 ID，不标记之后生成的通知。通知和关键业务写入在同一事务提交。

## 运行和后续约束

服务默认 `127.0.0.1:8080`，健康检查 `/api/health`。部署配置和 Windows 独立启动见 09-portability.md。后端没有打入前端资源。

当前资格列表逐条计算原因，教务写入通过数据库单行锁串行化。本阶段验证的是规则和事务正确性，不是大规模负载能力；扩大使用规模需测量并优化。数据库实际版本、测试命令和结果见 11-stage3-verification.md。
