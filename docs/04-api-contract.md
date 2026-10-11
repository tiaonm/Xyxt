# 接口契约

所有接口位于 /api，JSON 编码为 UTF-8，时间使用含时区的 ISO 8601 字符串，ID 使用字符串。接口以服务端会话识别当前用户，不接受客户端提供的操作者身份。

第四阶段已实现下列认证、基础资料、教学安排、选退课、课表、成绩、统计、通知、兴趣设置、推荐和学业进度接口。核心业务示例见 10-stage3-api.md，智能辅助字段与规则见 12-stage4-frontend.md。

## 响应约定

成功响应为 `{ "data": ... }`。分页 data 包含 items、page、pageSize、total，page 从 1 开始，默认 pageSize 为 20，上限 100。

失败响应为 `{ "code": "ENROLLMENT_FULL", "message": "该课程名额已满", "fieldErrors": [], "requestId": "..." }`。不向浏览器返回堆栈、SQL、数据库连接信息或会话秘密。

HTTP 400 表示格式或参数错误，401 表示未登录，403 表示角色不允许或 CSRF 校验失败，404 表示不存在或无记录权限，409 表示业务冲突或版本冲突，429 表示限流，500 表示未预期错误。前端不得将 HTTP 200 内嵌错误当作成功。

## 认证与个人设置

| 方法与路径 | 用途 | 权限 |
| --- | --- | --- |
| GET /auth/csrf | 建立匿名会话并获取 CSRF 令牌 | 公开 |
| POST /auth/login | 登录，成功后刷新 CSRF 令牌 | 公开，受限流与 CSRF 保护 |
| POST /auth/logout | 注销会话 | 登录用户 |
| GET /auth/me | 当前身份、角色和强制改密状态 | 登录用户 |
| PUT /auth/password | 验证旧密码后修改密码，清除旧会话 | 登录用户 |
| GET /me/profile | 当前用户档案 | 登录用户 |
| GET /me/interests | 当前学生兴趣标签 | 学生 |
| PUT /me/interests | 替换本人选择的兴趣标签 | 学生 |

强制改密状态只允许当前身份、修改密码、退出和获取 CSRF，不能进入其他业务接口。GET 接口不得产生业务写操作。

## 管理基础数据

管理员对 /admin/students、/admin/teachers、/admin/majors、/admin/classes、/admin/terms、/admin/courses、/admin/curriculum-plans、/admin/interest-tags 使用 GET 列表、GET /{id} 详情、POST 新建、PUT /{id} 更新。账号 /admin/users 提供列表、详情和新建，状态与密码使用下述专用接口。人员档案只停用；开课班只删除草稿；学期只删除计划状态；其他基础记录仅在无外键引用时可删除。删除通过 version 查询参数校验版本。

用户停用使用 PUT /admin/users/{id}/status，密码重置使用 POST /admin/users/{id}/reset-password。不允许管理员停用自己或停用最后一个启用管理员。密码摘要不进入任何响应。

学期节次使用 GET 和 PUT /admin/terms/{id}/periods。课程先修关系使用 GET 和 PUT /admin/courses/{id}/prerequisites，课程标签使用 PUT /admin/courses/{id}/tags。选课期间影响时段定义的修改被禁止。

## 教学安排

| 方法与路径 | 用途 |
| --- | --- |
| GET /admin/offerings | 按学期、课程、教师、状态查询 |
| POST /admin/offerings | 创建草稿开课班 |
| GET /admin/offerings/{id} | 开课详情及配置 |
| PUT /admin/offerings/{id} | 编辑并检查资格快照和时间变更限制 |
| POST /admin/offerings/{id}/publish | 校验后发布 |
| POST /admin/offerings/{id}/close | 关闭新增选课 |
| POST /admin/offerings/{id}/cancel | 检查成绩状态后取消，必须有原因 |
| GET /admin/offerings/{id}/enrollments | 查询修读记录及状态 |
| GET /teacher/offerings | 本人授课的开课班 |
| GET /teacher/offerings/{id}/students | 本人课程的有效学生名单 |

所有修改请求携带 version。取消、发布、关闭的重复请求不重复触发通知或审计。

## 学生选课

| 方法与路径 | 用途 |
| --- | --- |
| GET /student/offerings | 课程搜索，返回剩余名额及资格说明 |
| GET /student/offerings/{id} | 可见课程的完整详情 |
| GET /student/recommendations?termId= | 可选课程、推荐总分、分项解释和规则版本 |
| POST /student/enrollments | 请求体 offeringId，事务内选课 |
| POST /student/enrollments/{id}/drop | 本人退课 |
| GET /student/enrollments?termId= | 本人的修读与退课记录 |
| GET /student/timetable?termId=&week= | 本人指定学期教学周课表 |
| GET /student/grades?termId= | 本人已发布成绩 |
| GET /student/insights | 本人学分进度与学业提醒 |

课程列表与详情返回 eligible 与 reasons，reason 包含稳定代码和中文提示。实际选课资格代码包括 ENROLLMENT_FULL、SCHEDULE_CONFLICT、ALREADY_ENROLLED_COURSE、CREDIT_LIMIT、PREREQUISITE_NOT_MET、SELECTION_CLOSED、SCOPE_MISMATCH、TERM_NOT_ACTIVE、INACTIVE_RECORD、OFFERING_UNAVAILABLE。TIME_CONFLICT 用于管理端教师/教室冲突；TERM_ARCHIVED 用于归档后的配置及成绩写操作。推荐接口已复用同一资格服务；兴趣设置、评分字段和学分明细见 12-stage4-frontend.md。

选课成功返回修读 ID、开课班 ID、状态与 replayed（重复请求标志）。重复退课返回已退状态且不重复记录事件。其他学生修读 ID 对当前学生返回 404。选课列表要求 termId；分页先限制到专业/年级可见的发布或关闭课程。列表资格是读取时状态，最终结果以事务内提交复查为准。

## 成绩和统计

| 方法与路径 | 用途 |
| --- | --- |
| GET /teacher/offerings/{id}/grades | 本人课程有效名单及草稿或已发布成绩 |
| PUT /teacher/offerings/{id}/grades | 原子批量保存草稿，条目含 enrollmentId、score、version |
| POST /teacher/offerings/{id}/grades/publish | 全部有效成绩检查通过后发布 |
| PUT /teacher/offerings/{id}/grades/{gradeId} | 修改已发布成绩，必须包含 score、version 和 reason |
| GET /teacher/offerings/{id}/grades/{gradeId}/changes | 本人课程成绩更正历史 |
| GET /teacher/offerings/{id}/grade-statistics | 本人课程人数与已发布成绩统计 |
| GET /admin/offerings/{id}/grade-statistics | 管理员查询开课班统计 |
| GET /admin/grades | 管理员按学生、课程、学期查询成绩 |
| GET /admin/dashboard | 全校管理统计 |
| GET /admin/audit-logs | 关键变更记录 |

已发布成绩修改不得通过草稿批量接口绕过原因要求。成绩分布区间为 [0,60)、[60,70)、[70,80)、[80,90)、[90,100]，固定区间仅用于图表；及格率使用该学期配置的及格线。

补充只读接口：GET /me/terms（启用和归档学期）、GET /me/interest-tags（标签字典）、GET /admin/courses/{id}/tags；教师课表为 GET /teacher/timetable?termId=&week=。教师详情使用 GET /teacher/offerings/{id}，同样验证归属。

## 通知

GET /notifications 查询本人通知，GET /notifications/unread-count 返回本人未读数量，POST /notifications/{id}/read 标记本人单条通知已读，POST /notifications/read-all 标记当前已有通知已读。接口不能标记之后生成的通知，也不能指定其他接收者。

## 可选大模型接口边界

首版不提供已接通大模型的虚假入口。后续若实现 /assistant/query，只允许基于当前账号权限调用既有只读查询服务；不得执行任意 SQL、任意外部 URL 或将模型文本直接当作操作指令。变更选课数据仍调用显式选退课接口并由用户确认。

## 请假补充接口（V4）

新增三角色请假列表、详情、学生申请／撤回、教师或管理员审批接口，管理员档案列表 enabled 筛选、有效修读列表及班级负责教师配置。详细参数、权限、时间及状态规则见 [请假流程说明](15-leave-workflow.md)。角色路径并不单独构成操作授权，服务同时限制动作角色与记录归属。

## 教师工作台明细补充

- `GET /teacher/dashboard?termId=`：返回本人 `offeringCount`（全部状态开课班）、`publishedCount`（PUBLISHED）、`enrollmentCount`（ENROLLED 人次）及 `unreadCount`（本人跨学期未读通知）。授课统计由数据库汇总，不受列表分页上限影响。
- `GET /teacher/enrollments?termId=&offeringId=&page=&pageSize=`：本人授课班有效修读明细，含学生姓名、学号、行政班、课程、开课编号、学期与选课时间。多个课程分别计人次，排除退课和取消修读记录。传入其他教师的开课班不会获得其名单。
- `GET /teacher/offerings` 新增可选 `status` 筛选，供“已发布课程”卡片使用。教师身份始终来自登录会话，不接受客户端指定教师扩大范围。
