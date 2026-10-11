# 校园学生信息管理系统

**换电脑用 VS Code 打开源码：优先阅读 [源码与安装包交付指南](docs/21-source-handoff.md)。** 最新完整交付包包含 PowerShell、VC++、Node.js、VS Code 安装程序、Java/MySQL/Caddy/Maven 工具及当前源码的 Maven/npm 离线依赖；仅 VS Code 扩展需要自行安装。配套源码运行脚本会复用同级 app 安装目录的数据，保留迁移账号、课程和成绩。先按指南离线准备环境，再打开 campus.code-workspace，在两个终端分别启动前后端。下文“本机启动”属于原独立开发库工作流，不是配套迁移包的启动步骤。

2026-10-10 迁移包补充：已按用户要求提供包含当前全部数据和账号的私人安装包，20 个账号密码已在副本初始化、全部强制首次改密。新电脑首次启动自动导入，后续重启不覆盖数据或重置密码。当前电脑密码不变。安装说明见 [含数据迁移包](docs/19-data-package.md)，验证和测试清理记录见 [数据包验收](docs/20-data-package-verification.md)。历史版本和重复的独立安装 ZIP 已按用户要求清理；换电脑请使用 releases 目录中最新的 campus-complete-delivery 完整 ZIP，含数据安装 ZIP 位于完整交付包内部的 installer 目录。releases 另保留最新源码 ZIP、两个包的校验文件及换电脑操作指南；离线补全记录见 [离线交付验证](docs/23-offline-delivery.md)。

基于 Java Web、Vue 和 MySQL 的毕业设计项目，面向管理员、教师和学生，覆盖学生档案、教学安排、选课退课、课表、成绩、课程推荐、学业提醒和教学分析。

## 当前进度

2026 年 10 月 10 日：第五阶段 Windows 交付实现和本机迁移演练已完成，包含前后端独立发布、Caddy 正式入口、联合启停、随机初始密码、逻辑备份及空库恢复。完整后端回归 133 项、前端 API 测试 3 项及类型检查/构建通过；首装 28 项、三角色 64 项 HTTP 检查和 8 项生命周期检查通过，29 张表恢复内容一致。浏览器工具仍故障，最新页面点击、另一台实体电脑及正式网络验收待执行。千人查分与集中登录的已测边界见并发记录，未宣称零间隔千人建连已通过。原开发页面入口仍为 http://127.0.0.1:4173。

| 阶段 | 交付内容 | 完成标准 | 状态 |
| --- | --- | --- | --- |
| 1 需求与总体设计 | 需求范围、角色权限、业务规则、数据模型、接口契约、验收清单 | 核心业务和边界条件可指导开发 | 已完成 |
| 2 数据库与后端基础 | MySQL 建库迁移、演示数据、登录会话、权限校验、统一错误处理 | 可启动后端，登录与越权测试通过 | 已完成 |
| 3 核心业务 | 档案、班级、教学安排、并发选课、退课、课表、成绩与通知 | 三种角色的完整业务流程可通过接口运行 | 已完成 |
| 4 前端与智能辅助 | Vue 页面、推荐解释、学业提醒、教学分析 | 三种角色均能通过页面完成授权操作 | 已完成 |
| 5 联调与交付 | Windows 发布包、正式入口、备份恢复、迁移演练及验收记录 | 可交付运行，已测结果及限制可追溯 | 交付实现完成，浏览器/目标电脑待验收 |

各阶段按顺序推进，阶段状态以实际验证结果更新，不将计划中的能力计为已完成。

界面已按用户反馈调整为蓝白色校园教务风格，移除书本插画，首页突出教务数据、业务入口和学期日程。账号仍由管理员创建，不提供自助注册；新版截图见第四阶段验收记录末尾。

## 设计资料

- [需求与业务规则](docs/01-requirements.md)
- [架构与安全设计](docs/02-architecture.md)
- [数据库设计](docs/03-data-model.md)
- [接口契约](docs/04-api-contract.md)
- [验收方案](docs/05-acceptance.md)
- [阶段记录](docs/06-progress.md)
- [后端运行说明](docs/07-backend-setup.md)
- [第二阶段测试记录](docs/08-stage2-verification.md)
- [前后端分离与换机运行](docs/09-portability.md)
- [第三阶段接口使用说明](docs/10-stage3-api.md)
- [第三阶段测试记录](docs/11-stage3-verification.md)
- [第四阶段前端运行与使用](docs/12-stage4-frontend.md)
- [第四阶段验收与截图](docs/13-stage4-verification.md)
- [请假流程与管理员卡片使用说明](docs/15-leave-workflow.md)
- [并发设计与 1000 人压力测试](docs/16-concurrency.md)
- [Windows 发布包安装及迁移手册](docs/17-windows-release.md)
- [第五阶段验证记录与待验收项](docs/18-stage5-verification.md)

## 部署约束

前端与后端作为独立工程构建、运行和部署，Vue 构建结果不打入 Java JAR。Windows x64 发布包位于 releases；解压后依次运行 Install.cmd、Start.cmd，默认访问 http://127.0.0.1:4180，Stop.cmd 停止服务。需要 PowerShell 7.4+ 和 MySQL 所需的 VC++ 运行库。原数据换目录运行已完成逻辑备份恢复演练，不能直接携带 .runtime 或数据库目录联接迁移；具体步骤见安装及迁移手册。

## 本机启动

在项目根目录使用 PowerShell 7：

```powershell
pwsh -NoProfile -File .\scripts\Start-Database.ps1
pwsh -NoProfile -File .\scripts\Build-Backend.ps1
pwsh -NoProfile -File .\scripts\Start-Backend.ps1 -Demo
npm.cmd ci --prefix frontend
npm.cmd run build --prefix frontend
pwsh -NoProfile -File .\scripts\Start-Frontend.ps1 -Preview
```

首次准备后端环境先执行 scripts/Install-Tools.ps1 下载并校验独立工具；前端另需安装兼容的 Node（^20.19.0 或 >=22.12.0）。页面为 http://127.0.0.1:4173；后端健康检查为 http://127.0.0.1:8080/api/health。空数据库引导管理员 admin 的随机初始密码保存在本机 .runtime/local-secrets.json 中，首次登录必须改密。本机三个指定演示账号已更新为 Guangliyuan、Jiaoshi、Fengkaimao，临时密码只允许进入首次改密流程；详见 [账号与登录安全更新](docs/14-account-security.md)。

已有后端运行时，构建前先执行 `pwsh -NoProfile -File .\scripts\Stop-Services.ps1 -BackendOnly`，避免 Windows 进程占用旧 JAR。数据库可以保持运行。

## 来源与范围

原始设计资料为用户提供的《文档1.docx》《文档2.docx》，项目题目为“基于JavaEE+Vue的校园学生信息管理系统的设计与实现”。两份原文件保留在原目录，未修改。

用户已明确将文档2末段的选课、退课、课程容量和时间冲突检查纳入完整实现，并同意加入课程推荐、学业提醒、教学分析、个人课表和系统通知。大模型自然语言助手作为可选扩展，不作为首版完成条件。

## 开发目录约定

```text
backend/       Java 后端、数据库迁移与自动化测试
frontend/      独立 Vue 前端、依赖锁文件与构建配置
scripts/       环境检查、启动与演示辅助脚本
docs/          需求、设计与验证记录
.tools/        可选的项目独立工具环境，不纳入版本控制
```

当前实际验证数据库为项目独立的 MySQL 8.4.11，没有使用或修改电脑原有 MariaDB。测试库 campus_test 与演示库 campus 相互独立；后续性能及业务测试结果以实际执行记录为准。
