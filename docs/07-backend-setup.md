# 后端运行说明

当前实现覆盖数据库与身份权限基础。前端页面、教学与选课业务、成绩业务和智能辅助尚在后续阶段；此时访问后端只会得到 JSON 接口响应。

## 环境与固定版本

| 工具或依赖 | 本项目版本 |
| --- | --- |
| Java | Eclipse Temurin 21.0.12.1+1 |
| Maven | 3.9.11 |
| 数据库 | MySQL Community Server 8.4.11 |
| Spring Boot | 3.5.16 |
| MyBatis Spring Boot Starter | 3.0.5 |
| Flyway | 11.7.2，由 Spring Boot BOM 管理 |

Windows 脚本使用 PowerShell 7。所有命令在项目根目录执行。工具位于 .tools，随机凭据与运行日志位于 .runtime；两者均已加入 .gitignore。数据库入口 .runtime/mysql-data 是指向持久英文目录的联接，实际位置见下文。Maven 依赖缓存位于 .tools/m2，不要求全局安装 Java 或 Maven。

安装脚本使用固定的官方下载 URL 和 SHA256 清单。JDK 初次下载还核对了 Adoptium 提供的 SHA256，Maven 初次下载核对了发布源的 SHA512；MySQL 从官方 HTTPS 地址取得后记录 SHA256，用于后续重现同一安装包。

## 初次准备和启动

```powershell
pwsh -NoProfile -File .\scripts\Install-Tools.ps1
pwsh -NoProfile -File .\scripts\Start-Database.ps1
pwsh -NoProfile -File .\scripts\Build-Backend.ps1
pwsh -NoProfile -File .\scripts\Start-Backend.ps1 -Demo
```

已经下载的工具会校验后复用，已有数据库不会被重新初始化。MySQL 只监听 127.0.0.1:3307，后端默认只监听 127.0.0.1:8080。端口被其他进程占用时脚本拒绝启动，不结束既有进程。

MySQL 在中文实际路径下的原生重命名仍可能失败，仅加英文别名不足以解决；Temp 中的别名也可能被清理。自 2026-10-10 起，脚本在当前用户 LocalAppData/CampusRuntime 创建项目专属的持久英文别名及真实数据目录，配置使用真实英文 datadir。.runtime/mysql-data 指向该真实目录。可用 CAMPUS_RUNTIME_ROOT 指定其他持久英文路径，不能选临时目录；用户名含中文时必须设置此变量。

旧版本需先正常停止 MySQL，再运行 `scripts/Repair-DatabasePath.ps1`。脚本复制并逐文件校验数据，原目录保留为 .runtime/mysql-data-before-path-repair-时间戳；不会删除原数据。成功后再运行 Start-Database.ps1。备份与换机应使用逻辑导出，不能仅复制目录联接。

启动脚本后台运行服务且隐藏控制台窗口，并等待后端就绪。完成后可访问：

```text
http://127.0.0.1:8080/api/health
```

健康检查返回 data.status 为 UP，表示应用初始化完成且数据库可以查询。运行错误见 .runtime/backend.log、.runtime/backend-error.log、.runtime/mysql-error.log。

## 账号和演示数据

首次启动在空数据库创建管理员 admin，初始密码是 .runtime/local-secrets.json 中的 bootstrapPassword。首次登录只允许查看身份、修改密码和退出；必须改密后才能调用管理接口。

`-Demo` 显式开启演示导入。演示账号为 demo_teacher1 至 demo_teacher3、demo_student01 至 demo_student12，初始密码为同一凭据文件中的 demoPassword，全部要求首次改密。演示数据包含 2 个专业、3 个班级、3 名教师、12 名学生、2 个学期、8 门课程、9 个开课班及历史成绩。

演示数据只含虚构人员；导入使用事务，重复启动不会重置密码、覆盖用户修改或重复插入数据。不带 -Demo 时不会主动导入演示数据，已有演示数据也不会被删除。后续阶段会继续补充选课与成绩边界场景。

凭据文件用于本机开发，不纳入 Git 或公开交付。密码修改后以新密码登录，脚本不会将数据库里的新密码写回凭据文件。首次登录 HTTP 冒烟脚本使用最初的 bootstrapPassword，管理员改密后应改用自己的 API 客户端验证。

## 已实现的接口

| 方法 | 路径 | 用途 |
| --- | --- | --- |
| GET | /api/health | 应用就绪及数据库连通检查 |
| GET | /api/auth/csrf | 获取 CSRF 令牌和会话 Cookie |
| POST | /api/auth/login | 使用 JSON 账号密码登录 |
| GET | /api/auth/me | 当前身份与强制改密状态 |
| PUT | /api/auth/password | 验证旧密码并修改密码 |
| POST | /api/auth/logout | 退出登录 |
| GET | /api/me/profile | 当前账号自己的档案 |
| GET | /api/admin/users | 分页搜索账号 |
| GET | /api/admin/users/{id} | 查询账号 |
| POST | /api/admin/users | 创建账号及对应学生或教师档案 |
| PUT | /api/admin/users/{id}/status | 启用或停用账号 |
| POST | /api/admin/users/{id}/reset-password | 生成一次返回的临时密码并要求改密 |

新建学生须同时提交 name、studentNo、classId；新建教师须提交 name、teacherNo。账号与档案在同一事务中创建；重复学号或工号会将账号创建一并回滚。

## 调用顺序

API 客户端先 GET /api/auth/csrf，保存会话 Cookie，并读取 data.token 和 data.headerName。之后每个 POST、PUT、DELETE 请求携带同一会话 Cookie 和对应安全令牌请求头。

登录请求体为 `{"username":"admin","password":"实际初始密码"}`。登录成功会更换会话 ID 和 CSRF 令牌，客户端应重新 GET /api/auth/csrf。初次改密请求体为 `{"oldPassword":"实际初始密码","newPassword":"自行设置的新密码"}`。改密后所有旧会话失效，需重新获取 CSRF 并登录。

密码须为 10–72 位，包含大小写英文字母、数字及半角特殊符号；禁止空格、其他空白、常见弱密码及包含账号名称的密码。密码采用 BCrypt 摘要存储，接口不返回摘要。密码重置接口仅向有权限的管理员返回本次生成的临时密码，不记录进审计日志。

## 测试与停止

```powershell
# 单元测试、真实 MySQL 集成测试及打包
pwsh -NoProfile -File .\scripts\Build-Backend.ps1

# 打包后的程序已启动、管理员尚未改密时，运行真实 HTTP 冒烟检查
pwsh -NoProfile -File .\scripts\Smoke-Test.ps1

# 只停止项目后端
pwsh -NoProfile -File .\scripts\Stop-Services.ps1 -BackendOnly

# 停止项目后端并优雅关闭项目 MySQL
pwsh -NoProfile -File .\scripts\Stop-Services.ps1
```

集成测试只使用 campus_test 数据库与 campus_test 数据库账号。测试夹具在清理数据前同时检查库名和当前数据库账号，不触碰 campus 演示库。Flyway clean 被禁用，迁移版本记录不会被测试清理。

构建产物是 backend/target/campus-server-0.1.0.jar。测试报告位于 backend/target/surefire-reports。测试失败时构建脚本返回失败，不以打包成功代替测试通过。

## 外部部署配置

不使用本机启动脚本时，后端读取 DB_URL、DB_USER、DB_PASSWORD、BOOTSTRAP_USERNAME、BOOTSTRAP_PASSWORD、SERVER_ADDRESS、SERVER_PORT 和 COOKIE_SECURE 环境变量。空数据库必须提供满足策略的 BOOTSTRAP_PASSWORD；非空数据库启动不会重写管理员。

本机脚本明确禁用 JDBC TLS，仅适用于绑定回环地址的本地实例。外部部署应使用 HTTPS，同源反向代理，COOKIE_SECURE=true，并配置数据库 TLS 与独立迁移账号。当前不承诺公网部署或多实例限流能力。

## 已知限制

Spring Boot 管理的 Flyway 11.7.2 对 MySQL 8.4 输出“较新数据库版本尚未由其验证”的警告。本项目已在实际 MySQL 8.4.11 完成迁移、重复迁移和约束验证；该结果只覆盖本项目当前脚本。后续调整 Flyway 版本时须重新验证迁移兼容性。

当前登录限流保存在单实例有界内存中，应用重启后重置。站内通知、选课锁、成绩版本和推荐算法已有设计及表结构，相关业务接口仍待第三、四阶段实现。

## 官方参考

- [MyBatis 与 Spring Boot 版本对应关系](https://mybatis.org/spring-boot-starter/mybatis-spring-boot-autoconfigure/)
- [MySQL 8.4 官方下载页](https://dev.mysql.com/downloads/mysql/8.4.html)
- [Eclipse Adoptium](https://adoptium.net/temurin/releases/)
- [Maven 官方下载说明](https://maven.apache.org/download.cgi)
