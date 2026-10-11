# Windows 发布与迁移手册

补充：名称含 `with-data` 的私人迁移包已包含当前数据及初始化后的账号，首次 Start 会自动导入。该包以包根目录 README.md 为准，详见 19-data-package.md；本手册中“空库首次安装”段落适用于早先不含数据的安装包。

适用 Windows x64。第五阶段发布物包含独立 Vue 静态文件、Spring Boot JAR、Caddy 网页服务配置，以及启停、备份恢复和校验脚本。前端没有打入 JAR。数据库、后端仅监听本机，网页默认 http://127.0.0.1:4180。

## 安装并运行

1. 安装 [PowerShell 7.4 或更新版本](https://learn.microsoft.com/powershell/scripting/install/installing-powershell-on-windows)，并确保 `pwsh` 在 PATH 中。MySQL 需要 [Microsoft Visual C++ 2019/2022 x64 运行库](https://dev.mysql.com/doc/refman/8.4/en/windows-installation.html)。运行包不含这些系统组件；“offline”指 Java、MySQL、Caddy 三个运行时归档随包携带。建议预留至少 4 GB 磁盘空间，业务数据和备份另计。
2. 解压 ZIP 到可写目录，先执行 `pwsh -NoProfile -File scripts/Verify-Release.ps1` 核对全部发布文件。
3. 双击 `Install.cmd`。离线包从自带归档校验 SHA256 后解压；在线包需联网下载固定版本。之后运行不需要 Node、npm、Maven，也不需要联网。
4. 双击 `Start.cmd`。启动时不安装系统服务、不更改防火墙。等待出现 `Campus ready` 后打开以上地址。使用默认配置时，无需停止开发预览页面。
5. 首次安装账号是 `Guangliyuan`；随机临时密码在 `.runtime/portable-secrets.json` 的 `bootstrapPassword` 字段。登录后必须设置符合页面要求的新密码。没有默认通用弱密码，也没有自助注册；管理员创建教师和学生。
6. 双击 `Stop.cmd` 关闭本包的网页与后端，并正常关闭 MySQL。关闭脚本窗口不等于停止服务。停机期间的数据操作请先通知使用者。

不要把 `.runtime`、`backups` 发给无关人员。它们包含凭据或业务数据。脚本为新建凭据、备份目录及实际数据库目录设置当前 Windows 用户和 SYSTEM 的访问权限。发布 ZIP 不包含开发电脑的这些文件。

## 配置与物理数据位置

`deploy/portable.json` 默认数据库端口 13307、后端 18080、网页 4180。首次启动前可修改为未占用的不同端口。启动遇到占用会拒绝，不会关闭其他程序。首次安装后的数据库端口不能直接改，需按迁移流程迁入干净包；网页及后端配置可停机修改后重启。

中文解压路径可用。为规避 Windows MySQL 的中文物理路径问题，实际数据保存在 `%LOCALAPPDATA%/CampusRuntime/release-<目录哈希>-data`，定位值写在本包 `.runtime/portable-secrets.json` 的 `dataPath`。不要直接删除这个目录。若 Windows 用户目录含中文，先设置持久的英文路径环境变量 `CAMPUS_RUNTIME_ROOT`，例如 `C:\CampusRuntime`，确保当前用户可写。

不能通过搬动已经初始化的目录或复制旧 `.runtime` 迁移数据库。换电脑或换目录必须在新包中恢复逻辑备份。原数据目录和包不会自动删除。

## 备份与迁移

在 PowerShell 7 中进入原发布包目录：

```powershell
pwsh -NoProfile -File scripts/Stop-Portable.ps1 -ApplicationOnly
pwsh -NoProfile -File scripts/Backup-Data.ps1
pwsh -NoProfile -File scripts/Start-Portable.ps1
```

备份期间后端必须停止，数据库保持运行，并停止其他直接写库工具。备份使用 MySQL 单事务导出，保存全部业务表、Flyway 迁移历史、密码哈希及行数清单，校验前后行数、MySQL 扩展表校验值及 SQL 文件 SHA256；不导出 MySQL 系统账号。恢复后再次比较每表行数及内容校验值。备份不是加密文件，传输和存储请使用受控目录或加密介质。输出目录可用 `-OutputDirectory` 指定，完整保留 `campus.sql` 和 `backup.json`。

在另一电脑/目录解压新包，运行 Install 后，**先恢复，再运行 Start**：

```powershell
pwsh -NoProfile -File scripts/Restore-Data.ps1 -BackupDirectory 'D:\Migration\campus-时间戳'
pwsh -NoProfile -File scripts/Start-Portable.ps1
```

恢复会启动目标包的独立 MySQL、核对备份哈希，要求目标 `campus` 库没有任何表，使用仅拥有该库权限的账号导入，并核对每表行数。只能导入可信来源的备份，SHA256 用于检查意外损坏，不代表来源可信。导入失败会保留现场，不自动删库，使用另一干净包排查重试。恢复后继续使用原系统的用户名和已修改密码，不使用目标包的随机初始密码。

从本项目开发版迁出：先 `scripts/Stop-Services.ps1 -BackendOnly`，再 `scripts/Backup-Data.ps1 -Development`，最后 `scripts/Start-Backend.ps1` 恢复开发服务。开发版备份也可由新发布包的 Restore 导入。

## 校内访问与正式部署

默认只允许本机访问。局域网试运行可将 webHost 设置为本机局域网 IPv4 地址，其他电脑用该地址和 webPort 访问。这里只部署一份服务端，学生电脑使用浏览器；不要让每位学生各自运行一套数据库。防火墙放行须由部署人员按实际网络配置，后端及数据库无需对外开放。

正式承载多人账号时应配置已解析的域名，将 webHost 改为域名、https 设为 true，并安排证书签发所需网络及 80/443 转发；也可由学校现有 HTTPS 网关终止 TLS，但必须配套安全 Cookie 设置。HTTPS、校内防火墙和真实部署硬件尚需在目标环境验收。本地 HTTP 模式用于本机展示和迁移检查。

Caddy 配置参考 [SPA 与 API 分离的官方模式](https://caddyserver.com/docs/caddyfile/patterns)：`/api` 保留原路径转发到后端、静态 assets 长缓存、页面入口重新校验缓存；后端不可用返回 503 JSON 与 Retry-After。没有业务写操作自动重试。

## 故障排查与容量边界

日志在 `.runtime/backend.log`、`backend-error.log`、`web-error.log` 和实际数据目录 `mysql-error.log`。初次启动失败先阅读相应日志，再 Stop，修正后 Start。端口冲突不会强制停止其他进程。PID 文件还核对启动时间和程序路径，以避免复用 PID 时停止无关进程。

反向代理仅服务一台后端；会话和成绩缓存均在该进程中，重启需要重新登录。不能直接复制多台后端做负载均衡。1000 在线用户的本机查分测试通过，但千人零间隔新建连接测试未通过，集中登录存在排队等待，详见 `16-concurrency.md`。增加 Caddy 不等于已验证目标服务器容量；上线前需在目标设备重跑压力测试。

## 重新制作发布包

开发项目运行后端测试构建与前端测试构建后，执行：

```powershell
pwsh -File scripts/Export-Release.ps1
pwsh -File scripts/Export-Release.ps1 -IncludeRuntimes
```

分别生成在线安装包和带运行时归档的包，均附 ZIP 的 SHA256 文件和包内逐文件 manifest。归档通过白名单复制，不含开发账号、业务数据库、日志、测试数据或 node_modules。Java/MySQL/Caddy 原始归档保留原附带许可证，安装时一起解压；固定下载地址和哈希在 deploy/runtime-manifest.json。当前为 Windows x64，其他系统未经验证。
