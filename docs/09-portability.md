# 前后端分离与 Windows 换机运行

2026-10-10 第五阶段更新：完整 Windows 发布包、Caddy 正式入口、联合启停及逻辑备份恢复已交付，同机中文目录迁移演练通过；最新操作请使用 [Windows 发布与迁移手册](17-windows-release.md)，实际结果和未执行的目标电脑/浏览器验收见 [第五阶段记录](18-stage5-verification.md)。下文保留分组件部署与前期设计背景，不再将其中“第五阶段待执行”的历史规划视为最新状态。

前端、后端和数据库是独立组件。用户已明确要求前后端分离，并要求可以搬到其他电脑运行；当前优先保证 Windows，macOS 和 Linux 尚不属于已验证环境。

第四阶段已有可运行的独立 Vue 前端和 Java 后端，前端命令见 12-stage4-frontend.md。此前导出的后端独立包不包含前端、Java 运行环境、MySQL 服务或原电脑的数据，不能将它当作完整系统安装包。

## 前后端分离方式

| 组件 | 工程与构建结果 | 运行职责 |
| --- | --- | --- |
| 前端 | frontend 独立 Vue 工程，构建为 dist 静态文件 | 页面、表单、课表、图表，通过 HTTP 调用接口 |
| 后端 | backend 独立 Maven 工程，构建为可执行 JAR | 认证、权限、业务规则、数据库访问 |
| 数据库 | 独立 MySQL 服务 | 持久保存账号、档案、选课和成绩 |

前端不使用 JSP 或 Thymeleaf，不将 Vue 页面嵌入 Java 模板，也不将前端构建结果打入后端 JAR。前后端各自安装依赖、测试、构建和部署。浏览器不能直接连接数据库。

开发时，Vue 开发服务器通过 /api 代理访问 Java 后端；正式运行时，静态文件服务器负责前端，并将 /api 转发给单独运行的后端。两个服务仍然独立，统一浏览器访问入口是为了简化会话 Cookie 和 CSRF，不表示合并代码或运行进程。

```mermaid
flowchart LR
    B[浏览器] --> F[前端静态服务]
    F -->|转发 /api| A[独立 Java 后端]
    A --> D[(独立 MySQL)]
```

前端请求默认使用相对地址 /api，后端地址由开发代理或部署代理配置，不在页面代码中写死 localhost、个人 IP 或个人目录。当前不开放任意来源跨域；如果以后确实需要两个不同网站域名直接通信，再配置明确的来源白名单与会话策略。

## 方式一 搬迁整个源码项目

这适合继续开发、答辩演示或使用全新演示数据。目标电脑准备 PowerShell 7，将源码项目放入任意有写权限的目录，然后运行：

```powershell
pwsh -NoProfile -File .\scripts\Install-Tools.ps1
pwsh -NoProfile -File .\scripts\Start-Database.ps1
pwsh -NoProfile -File .\scripts\Build-Backend.ps1
pwsh -NoProfile -File .\scripts\Start-Backend.ps1 -Demo
```

首次下载工具及 Maven 依赖需要网络。脚本从自身目录推导项目位置，不依赖原电脑用户名和磁盘路径。目标电脑会生成自己的随机数据库密码、管理员临时密码、配置文件和运行目录。

以上为后端启动步骤。目标电脑另装兼容的 Node（^20.19.0 或 >=22.12.0），执行 `npm.cmd ci --prefix frontend`、`npm.cmd run build --prefix frontend` 和 `pwsh -NoProfile -File .\scripts\Start-Frontend.ps1 -Preview`，访问 127.0.0.1:4173。本阶段使用开发预览服务；正式静态服务和联合启动入口在第五阶段交付。

源码迁移时复制 backend、frontend（含依赖锁文件）、scripts、docs、deploy、README.md 和 .gitignore。无需复制 target、node_modules、日志、PID、旧 MySQL 配置或数据库数据目录。需要离线迁移时，应提前准备工具和依赖缓存，并在第五阶段验证离线安装包，当前不承诺离线一键可用。

## 方式二 只运行后端发布包

这适合目标电脑已经安装 Java 21 和 MySQL 8.4 的场景。只运行已构建 JAR 不需要 Maven；前端构建完成后，静态文件运行也不需要 Node 开发服务器。

在开发电脑执行以下命令可以导出当前后端组件：

```powershell
pwsh -NoProfile -File .\scripts\Export-BackendPackage.ps1
```

压缩包包含后端 JAR、配置示例、独立启动脚本、本说明和 SHA256 清单。它不包含原电脑凭据、日志、源码缓存和数据库数据。解压后的文件结构为：

```text
backend/campus-server-0.1.0.jar
scripts/Run-Backend.ps1
deploy/backend.env.example
manifest.json
README.md
```

在目标电脑完成以下步骤：

1. 安装 Java 21、PowerShell 7 和 MySQL 8.4。
2. 在 MySQL 中创建一个空的 campus 数据库，使用 utf8mb4；创建对应数据库用户，并授予该数据库范围的建表和读写权限。这里填写的是数据库账号，与网页管理员账号不同。
3. 复制 deploy/backend.env.example 为本地 .runtime/backend.env，填写目标电脑自己的数据库地址、端口、用户名和密码。
4. 空数据库首次启动须设置 BOOTSTRAP_PASSWORD，须为 10–72 位，含大小写英文字母、数字及半角特殊符号，无空格、其他空白，不含账号名称或常见弱密码；这是首次网页管理员密码。已有账号数据时可留空。
5. 核查配置，然后启动后端。

```powershell
New-Item -ItemType Directory -Force .runtime
if (-not (Test-Path .\.runtime\backend.env)) {
    Copy-Item .\deploy\backend.env.example .\.runtime\backend.env
}
# 用文本编辑器打开 .runtime/backend.env，填写目标电脑的实际配置后再继续。

pwsh -NoProfile -File .\scripts\Run-Backend.ps1 -ConfigPath .\.runtime\backend.env -CheckConfig
pwsh -NoProfile -File .\scripts\Run-Backend.ps1 -ConfigPath .\.runtime\backend.env
```

也可以直接用文本编辑器将示例另存为 .runtime/backend.env。不要在已经有配置时用示例覆盖它。-CheckConfig 只检查配置格式、必要字段、Java 版本和 JAR，不代表数据库已连接成功；正式启动后再检查 /api/health。

启动脚本优先使用项目内 Java，其次 JAVA_HOME，最后查找 PATH；也可通过 -JavaPath 指定 java.exe。通过 -JarPath 可以指定 JAR 位置。配置文件按字面值读取，不执行 PowerShell 命令，不展开变量，也不向控制台打印密码。

可配置项包括数据库连接、后端监听地址与端口、初始管理员、Cookie 安全属性及演示开关。默认仅供本机访问，示例 JDBC URL 禁用 TLS 仅用于本机独立数据库；外部数据库连接应按其实际 TLS 要求配置。

## 搬迁已经录入的数据

代码和数据需要分别迁移。复制 JAR 或源码不会自动带走学生档案、选课、成绩或已有账号。

2026-10-10 的 Windows 路径修复后，实际 MySQL 数据在当前用户 LocalAppData/CampusRuntime 的项目专属目录，项目内 .runtime/mysql-data 只是目录联接。不要把这个联接当成数据库备份，也不要将原电脑的联接复制到目标电脑。英文存储根目录可通过 CAMPUS_RUNTIME_ROOT 设置；旧版本迁移工具 Repair-DatabasePath.ps1 保留原始数据副本。正式数据迁移仍遵循下述逻辑备份流程。

迁移前先停止业务写入，使用 MySQL 的逻辑备份方式导出校园业务数据库；备份需包含表结构、业务记录和 flyway_schema_history 迁移历史，不导出系统账号库。备份中包含个人资料和密码摘要，应按校内数据文件保存和传递。

目标电脑先创建空数据库与新的数据库访问账号，再导入逻辑备份，最后启动后端。导入数据的账号使用目标电脑的数据库凭据；迁移过来的网页登录账号和原密码保持不变。不要先导入演示数据再覆盖真实数据，也不要直接复制原电脑的 MySQL 数据目录来跨环境迁移。

完整的数据导出、空库恢复脚本以及恢复后的一致性检查列入第五阶段交付。当前已验证的是本机重启后的数据保留，还没有在另一台实体电脑上完成恢复测试。

## 最终交付要求

完整系统交付将包括：独立前端源码与构建产物、后端源码与 JAR、数据库迁移、可选演示数据、配置模板、Windows 启停脚本、数据备份与恢复说明、依赖版本和验收记录。

第五阶段增加以下迁移验收项：换一个项目目录启动；全新环境初始化；已有数据恢复；修改后端与数据库连接配置；三个角色登录；前端代理访问；选退课与成绩操作；重新启动后数据仍存在。仅在实际验证后标记通过。

Windows 是当前优先验证目标。Java 和 Vue 工程保持标准结构，后续可以增加 Linux 或 macOS 运行脚本；当前下载的 .tools 工具是 Windows x64 二进制，不能直接用于其他系统。
