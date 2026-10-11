# 第四阶段：前端与智能辅助

本阶段完成独立 Vue 前端、三角色页面，以及可解释推荐、学业进度和教学分析。后端 JAR 和前端 dist 分开构建、分开运行。当前是本机开发与演示版本，完整 Windows 交付和数据迁移在第五阶段完成。

## 本机访问与启动

本机页面入口：<http://127.0.0.1:4173>。后端为 127.0.0.1:8080，项目独立 MySQL 为 127.0.0.1:3307。

在项目根目录使用 PowerShell 7。已有后端运行时无需重复构建或启动：

```powershell
# 后端与数据库未运行时：
pwsh -NoProfile -File .\scripts\Start-Database.ps1
pwsh -NoProfile -File .\scripts\Start-Backend.ps1 -Demo

# 首次安装前端依赖需要网络；已有 node_modules 时可跳过安装。
npm.cmd ci --prefix frontend
npm.cmd run build --prefix frontend
pwsh -NoProfile -File .\scripts\Start-Frontend.ps1 -Preview
```

后端 JAR 尚不存在时，先执行 `scripts/Build-Backend.ps1`。更新已运行的后端前，先执行 `scripts/Stop-Services.ps1 -BackendOnly`，避免 Windows 占用 JAR。完整环境初始化见 [后端运行说明](07-backend-setup.md)。

开发前端时运行以下命令之一，访问 127.0.0.1:5173：

```powershell
pwsh -NoProfile -File .\scripts\Start-Frontend.ps1
# 或在终端中运行，Ctrl+C 停止：
npm.cmd run dev --prefix frontend
```

预览脚本在后台启动 Vite，端口占用时明确报错，不接管其他进程。日志和 PID 位于 .runtime。停止本项目两个前端模式：

```powershell
pwsh -NoProfile -File .\scripts\Stop-Frontend.ps1
```

Vite preview 用于本机验收；第五阶段将提供独立静态服务、代理配置和完整发布包。刷新页面可加载重新构建的 dist；预览模式不会自动更新旧页面中的资源。

## 账号

正常管理员账号为 `admin`，初始随机密码在本机 `.runtime/local-secrets.json` 的 bootstrapPassword 字段。首次登录必须改密；已经修改过时使用修改后的密码。演示学生与教师的初始密码在同一文件的 demoPassword 字段。

本次浏览器验收另建了明确命名的虚构账号，保留供本机查看效果：

| 角色 | 账号 |
| --- | --- |
| 管理员 | Guangliyuan |
| 教师 | Jiaoshi |
| 学生 | Fengkaimao |

本机这三个联调账号已按用户要求更名，原有身份 ID、教师学生档案及教务记录保留。对应临时密码分别保存在 `.runtime/ui-demo-accounts.json` 的 adminPassword、teacherPassword、studentPassword 字段。三个账号及其他已有账号均要求下次成功登录后先改密；临时密码不能用于访问业务页面。改密后本地文件不会同步保存新密码。Prepare-UiDemo.ps1 检测 customized 标记后直接退出，防止重新初始化。此更名是本机一次性配置，不作为新电脑的默认弱密码账号种子。详见 14-account-security.md。

只有需要在全新本地演示库中复现联调环境时才执行 `scripts/Prepare-UiDemo.ps1`。它要求已有 DEMO-CS 演示资料，在 campus 库中显式增加虚构的管理员、教师、两名学生、两个学期和三门课；已有联调账号则不重复导入。它不自动执行、不会刷新已存在学期的日期，也不会复制本次浏览器实际录入的成绩。不要对正式业务库运行该辅助脚本。

## 页面能力

| 角色 | 页面及操作 |
| --- | --- |
| 管理员 | 总览；专业、行政班、学生、教师、课程、学期、培养计划和兴趣标签；先修与课程标签；学期节次；开课草稿、排课、发布、关闭、取消；名单、统计、成绩查询、账号状态与重置、审计 |
| 教师 | 总览、本人授课、有效学生名单、教学周课表、批量成绩草稿、发布、带原因更正、历史与统计图 |
| 学生 | 学习概览、可选条件、选退课、推荐分项、周课表、修读记录、本人已发布成绩、学业进度、兴趣偏好 |
| 共用 | 登录、首次改密、个人资料、密码修改、本人站内通知、退出、会话失效后重新登录 |

成绩录入区分空值与 0 分，范围为 0–100，最多一位小数。每页最多 50 人，只提交修改条目；未保存时阻止翻页，离开前提示。接口原子校验仍是最终依据。已发布成绩只能经更正入口提交原因，调整达到 20 分会提醒复核。

列表请求按最新一次查询显示结果；失败时显示错误，不沿用另一学期的旧列表。编辑失败保留输入；会话失效后可在当前页重新登录并继续提交，不自动重试业务写入。

## 智能辅助的计算规则

推荐采用确定性规则 `campus-rules-1.0`。先复用选课资格服务，过滤窗口、容量、重复、范围、学分上限、先修和时间冲突，再评分：

| 分项 | 计算 |
| --- | --- |
| 专业 / 30 | 限定并匹配本专业 30；不限专业 15 |
| 年级 / 20 | 限定并匹配入学年级 20；不限年级 10 |
| 兴趣 / 30 | 30 × 匹配标签数 ÷ 学生兴趣数，四舍五入保留两位；未选兴趣为 0 |
| 学分计划 / 20 | 已配置计划、尚缺选修学分且为选修课时 20，否则 0 |

按总分降序、课程编号和开课编号升序排列。页面展示全部分项、原因和规则版本；选择时由后端重新检查，读取时的推荐不预占名额。当前不接入大模型，不需要外部 API 密钥。

学业进度跨全部学期，只计本人有效修读的已发布及格成绩。同课程按照学期开始日、修读时间和修读编号排序，取首次通过的学分和性质快照；重复通过不重复计分。正在修读学分另列。缺少培养计划时明确显示未配置，不推算毕业资格。历史不及格记录会注明该课程是否已有通过记录。

教学分析只统计有效修读的已发布成绩。分布使用固定区间，及格率按对应学期及格线计算；没有发布成绩时显示暂无数据。教师总览的“本页”数量明确限定为该页最多 100 个开课班，单课程统计使用全部有效名单。

## 新增接口

以下路径均带 `/api` 前缀，响应仍使用 `{data: ...}`：

| 方法与路径 | 输入与输出 |
| --- | --- |
| GET /me/interests | 学生本人兴趣，返回 ids 和学生档案 version |
| PUT /me/interests | `{version, ids}`，原子替换，最多 100 个不重复有效标签，版本递增并审计；仅学生 |
| GET /student/recommendations?termId=&page=&pageSize= | 仅合格开课班，返回分页、score、scores、tags、ruleVersion、generatedAt、interestCount |
| GET /student/insights | 已获与在修学分、计划及差额、首次通过明细、不及格记录、未读通知和规则说明 |

管理员总览补充 classCount；管理员成绩查询补充 offeringCode。推荐与进度查询在一致性事务快照内计算，当前逐课程校验适合毕业设计和小规模演示，尚未经过大规模性能压测。

## 工程与换目录原则

实际验证版本：Node 20.19.6、Vue 3.5.43、Vue Router 4.6.4、Element Plus 2.13.6、ECharts 6.1.0、Vite 8.3.4、TypeScript 5.9.3。依赖锁文件为 frontend/package-lock.json，使用 npm ci 复现。

前端要求 Node `^20.19.0 || >=22.12.0`；目标 Windows 电脑需自行准备兼容的 Node 和 PowerShell 7。此前的 Install-Tools.ps1 安装后端工具，不安装 Node。

浏览器始终请求相对 `/api`，数据库密码仅由后端读取。开发与预览代理从 frontend/.env.local 的 `CAMPUS_API_TARGET` 读取目标，示例见 frontend/.env.example；修改后需重启前端服务。该变量只用于服务器代理，不使用会打入浏览器的 VITE_ 前缀。

复制项目时保留 frontend 的源码、package.json、package-lock.json 和配置；不复制 node_modules、.runtime 和旧 PID。脚本从自身目录推导项目位置。实际换目录、空库恢复和完整 Windows 包的验收在第五阶段执行，当前不宣称已在另一台实体电脑运行。

截图与实际测试见 [第四阶段验收记录](13-stage4-verification.md)。
