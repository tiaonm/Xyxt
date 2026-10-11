# 换电脑操作指南：安装运行与 VS Code 打开源码

本交付包适用于 Windows 10/11 x64。包含完整前后端源码、已验收的含数据安装包，以及本版本安装、运行和源码构建所需的软件与依赖缓存。**除 VS Code 扩展按用户要求自行安装外，不需要到 GitHub、Maven 仓库或 npm 网站另行下载才能构建当前版本。** 安装包数据为 2026-10-10 制作时的快照，以安装包内 migration/backup.json 为准；打包后旧电脑新增的数据不会自动同步。

本文中的编辑器是 **Visual Studio Code（VS Code，蓝色图标）**。如果说的“VS”是 Visual Studio（紫色图标），也可以查看源文件；下面提供的是本项目在 VS Code 中的操作路径。

## 一、交付包里有什么

完整解压交付 ZIP 后，目录为：

```text
CampusDelivery/                 目录名可自定
  换电脑操作指南.md             本说明
  README.txt                   简短入口说明
  delivery-manifest.json        文件校验值
  prerequisites/               新电脑的软件安装程序
    PowerShell-7.6.6-win-x64.msi
    VC_redist.x64.exe
    node-v24.21.0-x64.msi
    VSCodeUserSetup-x64-1.141.0.exe
  installer/
    campus-windows-with-data.zip  含当前账号和数据的安装包
  source/
    campus.code-workspace      用 VS Code 打开的工作区文件
    README.md
    backend/                   Java 后端源码、数据库迁移、自动化测试
    frontend/                  Vue 前端源码、依赖锁文件、前端测试
    scripts/                   构建、启动、备份及迁移工具
    deploy/                    部署配置模板
    docs/                      需求、设计、操作和验收说明
  devtools/
    maven.zip                  已校验的 Maven 3.9.11
    maven-repository.zip       后端构建依赖及插件
    npm-cache.zip              前端锁定版本的 npm 离线缓存
    offline-dependencies.json  依赖校验与版本对应清单
  app/                         下一节由你解压安装包创建
```

只需复制这个完整交付 ZIP 到新电脑即可带走源码和安装包；不要复制旧电脑的 .runtime、node_modules 或 MySQL 物理数据目录。单独的 source ZIP 也会提供，但它不包含业务数据和初始密码清单，运行含数据的源码版仍需配套安装包。

## 二、只安装并运行系统

1. 把完整交付 ZIP 解压到一个有写权限的位置，例如 `C:\CampusDelivery`。给安装、源码依赖、数据库和后续备份预留至少 8 GB 可用空间。Windows 文件资源管理器即可解压，不需要额外下载解压软件。
2. 打开包内 `prerequisites`：先双击 `VC_redist.x64.exe` 安装运行库，再双击 `PowerShell-7.6.6-win-x64.msi`，保留加入 PATH 的选项。已有满足要求的软件可跳过相应安装；出现安装或重启提示时按安装程序处理。安装完成后重新打开终端。Windows 自带 PowerShell 5.1 不能代替 PowerShell 7。
3. 将 `installer/campus-windows-with-data.zip` **再次解压**到同级的 `app` 目录。确认存在 `app/Install.cmd`，不要多套一层同名目录，也不要直接在压缩包预览里运行。
4. 双击 `app/Install.cmd`，等待 Java、MySQL、Caddy 解压完成。然后双击 `app/Start.cmd`，第一次启动会自动导入数据。
5. 在浏览器打开 **http://127.0.0.1:4180**。结束使用时双击 `app/Stop.cmd`。再次使用只需 Start.cmd。

| 身份 | 初始账号 | 初始密码 |
| --- | --- | --- |
| 管理员 | Guangliyuan | admin |
| 教师 | Jiaoshi | admin |
| 学生 | Fengkaimao | 123456 |

首次登录必须修改密码，新密码需 10–72 位，包含大写、小写英文字母、数字及半角特殊符号，不允许空格，拒绝常见弱密码。其余账号的初始密码在 `app/credentials/initial-accounts.txt`。修改后使用新密码，重启不会恢复初始密码。

Java/MySQL/Caddy 的归档已在内层安装 ZIP 中，PowerShell 和 VC++ 安装程序在外层 prerequisites 中，Maven 和源码依赖缓存在 devtools 中。内层安装 ZIP 的旧说明提到“提前准备”软件时，从外层 prerequisites 安装即可。全部文件都在这一个完整交付包里。

## 三、在 VS Code 打开并运行源码

### 1. 准备编辑器和 Node.js

- 双击包内 `prerequisites/VSCodeUserSetup-x64-1.141.0.exe` 安装 VS Code。
- 双击包内 `prerequisites/node-v24.21.0-x64.msi` 安装 Node.js 24 LTS，保留 npm 和 PATH 选项。**不要勾选额外自动安装 native modules 开发工具的选项**；当前项目使用随依赖提供的预编译组件，不需要另行下载 Chocolatey、Python 或 Visual Studio C++ 开发工具。
- 先完成下一节的 Prepare，再在 VS Code 中选择“文件 → 从文件打开工作区”，打开 `source/campus.code-workspace`，这样编辑器可以直接使用已准备好的本地依赖。
- 根据工作区推荐安装 **Extension Pack for Java**、**Vue - Official** 和 PowerShell 扩展。这些扩展是用户明确允许通过 VS Code 下载的例外。Java 项目需要打开整个文件夹，不能只打开单个 .java 文件。参见 [VS Code Java 官方说明](https://code.visualstudio.com/docs/java/java-tutorial) 与 [Vue 官方工具说明](https://vuejs.org/guide/scaling-up/tooling.html#ide-support)。

Prepare 会给当前解压目录的工作区写入本机 JDK 和 Maven 缓存路径，并启用 Java Maven 离线导入。无需设置全局 JAVA_HOME。如果 Java 扩展仍提示选择 JDK，按 `Ctrl+Shift+P` 搜索 `Java: Configure Java Runtime`，将项目 JDK 设为 `app/.tools/java/jdk-21.0.12.1+1` 的实际完整路径。

### 2. 第一次准备源码环境

先完成第二节安装；如果已经通过 Start.cmd 启动系统，先双击 **app/Stop.cmd**。源码模式和安装版共用这一份业务数据，按下面步骤切换运行。

第一次先在文件资源管理器进入 `source` 文件夹，在地址栏输入 `pwsh` 并回车，即可在该目录打开 PowerShell 7。下面所有源码命令都在 source 目录执行；准备完成后也可以使用 VS Code 的“终端 → 新建终端”。

```powershell
pwsh -NoProfile -File .\scripts\Start-Source.ps1 -Mode Prepare
```

此命令将自动完成：

1. 检查配套安装目录 `../app`、Java 21 和 Node.js。
2. 校验并解压 `../devtools` 内的 Maven、Maven 依赖仓库和 npm 缓存。
3. 使用 Maven `-o` 和 npm `ci --offline --no-audit --no-fund`，离线编译后端、安装前端依赖并进行类型检查和构建。
4. 启动安装目录的数据库；首次使用时导入包内数据，以后沿用已有数据和已修改的密码。

**当前版本第一次准备也能离线完成。** 初次解压和构建可能需要数分钟；缺少依赖文件时脚本会报错，不会悄悄转为联网下载。此命令跳过后端自动化测试，避免将业务库当作测试库；编译成功不等于重新跑过全部业务测试。

默认支持随包 pom.xml 和 package-lock.json 对应的依赖。如果以后自行新增或升级库，需要重新制作对应离线缓存，或在有网络时明确追加 `-AllowOnline`。这种后续改动不包含在本次固定版本的离线依赖中。只需修改页面和业务 Java 代码而不更改依赖时，可继续离线构建。

如果安装目录不是同级 `app`，在 Prepare、Backend、Frontend 三条命令中均追加 `-RuntimeDirectory "实际安装目录"`，例如 `-RuntimeDirectory "D:\MyCampus\app"`。目录路径带空格时必须用引号。

### 3. 分别启动后端和前端

第一个终端执行（保留终端运行）：

```powershell
pwsh -NoProfile -File .\scripts\Start-Source.ps1 -Mode Backend
```

出现后端启动完成后，新建第二个终端执行：

```powershell
pwsh -NoProfile -File .\scripts\Start-Source.ps1 -Mode Frontend
```

浏览器打开 **http://127.0.0.1:5173**。使用同一批账号；如已在安装版首次登录时改密，这里使用修改后的密码。

也可以通过 VS Code “终端 → 运行任务”依次选择工作区提供的“首次准备源码环境”“启动源码后端”“启动源码前端”。终端命令是主要操作方式，不需要直接对 Java 入口文件按 Run 来猜数据库配置。

| 用途 | 默认地址或端口 |
| --- | --- |
| 安装版网页 | http://127.0.0.1:4180 |
| 源码开发网页 | http://127.0.0.1:5173 |
| 源码后端健康检查 | http://127.0.0.1:8080/api/health |
| 共用的 MySQL 数据库 | 127.0.0.1:13307，数据库 campus |

前端和后端独立运行，前端会代理 /api 请求到源码后端。不要把数据库密码填到网页或前端源码中；启动脚本读取新电脑安装目录内自动生成的数据库凭据。

### 4. 修改代码与结束运行

- 修改页面：编辑 `frontend/src` 下的 Vue/TypeScript 文件，保存后前端开发服务自动刷新。
- 修改后端：编辑 `backend/src/main/java`，在后端终端按 `Ctrl+C` 停止，再执行 Backend 命令；每次启动会重新构建后端。
- 修改依赖后：停止两个源码进程，重新执行 Prepare，再分别启动。业务数据会继续保留。
- 结束使用：两个终端分别按 `Ctrl+C`，再双击 `app/Stop.cmd` 关闭数据库。
- 切回安装版：先停止两个源码进程，再运行 `app/Start.cmd`。安装版仍运行交付时的编译版本；修改源码不会自动替换 app 内的 JAR 或网页构建结果。

源码模式使用的是 app 的同一份数据库，因此新增、修改、删除记录都会反映到安装版。需要试验破坏性改动时，应另外建立隔离实例。要备份时，先停止两个源码进程；在 app 目录执行 `pwsh -File scripts/Stop-Portable.ps1 -ApplicationOnly`，再执行 `pwsh -File scripts/Backup-Data.ps1`（数据库保持运行）。备份恢复规则详见源码 `docs/17-windows-release.md`。

## 四、常见问题

- **找不到 pwsh**：安装 PowerShell 7.4+ 后重新打开 VS Code；确认 `pwsh --version` 正常。
- **提示禁止运行脚本或脚本未签名**：如果 ZIP 是从浏览器下载，先在 ZIP 的“属性”中勾选“解除锁定”，再解压。在你自己的电脑且允许更改个人脚本策略时，可在 PowerShell 7 执行 `Set-ExecutionPolicy -Scope CurrentUser RemoteSigned`；单位电脑应遵循管理员的策略。该命令不属于项目初始化命令，启动脚本不会自行更改系统执行策略。
- **找不到 node/npm**：重新打开终端，运行 `node --version`、`npm.cmd --version`。本项目使用 npm.cmd，避免 PowerShell 把 npm.ps1 的执行策略问题混淆成缺依赖。
- **提示缺少安装目录文件**：核对 `source` 与 `app` 同级，且 `app/Install.cmd` 存在；只解压外层交付包还不够。
- **提示 installed backend is running**：先运行 app/Stop.cmd，源码命令不会擅自结束已有服务。
- **8080 或 5173 被占用**：不要关闭不认识的进程。将 Backend 和 Frontend 命令都追加 `-BackendPort 18081 -FrontendPort 5174`，然后打开 http://127.0.0.1:5174。
- **提示 offline dependencies missing**：必须解压完整交付包，并保持 source 与 devtools 同级；单独源码 ZIP 不包含离线依赖。不要删除数据库来处理依赖问题。
- **提示离线缓存缺包**：检查 devtools 文件完整性；如果是自行修改了 pom.xml 或 package-lock.json，需为新的依赖重新准备缓存，或显式使用 `-AllowOnline`。保持原版本时无需开启联网回退。
- **中文 Windows 用户目录报 ASCII path 错误**：使用具有写权限的英文目录，并在启动前设置环境变量 CAMPUS_RUNTIME_ROOT 指向英文路径，例如 C:\CampusRuntime。该值选定后应保持一致；不要在初始化后随意换目录。
- **移动已运行过的 app 后报数据目录不匹配**：先在原位置做逻辑备份，再恢复到新位置的全新安装目录，不能直接移动数据库联接。相关说明见 docs/17-windows-release.md。
- **只看到一批初始数据**：安装包携带的是制作时快照，旧电脑后续修改需要再次备份迁移；两台电脑不会自动同步。

## 五、交付与验证边界

单独源码包包含业务源码、Flyway 迁移、自动化测试源文件、锁文件及设计说明；不包含旧电脑运行目录、数据库凭据、业务 SQL 快照、密码清单、依赖缓存、测试截图或测试日志。完整交付包另包含安装程序和依赖缓存，其安装 ZIP 按用户要求包含业务数据和初始密码清单，请妥善保管。开发和运行当前项目不依赖 Git、Docker 或 Python，因此无需为这些额外软件另行安装。

已有安装包的验证见 docs/20-data-package-verification.md；源码启动检查见 docs/22-source-handoff-verification.md；离线补全的验证见 docs/23-offline-delivery.md。另一台实体电脑的 MSI/EXE 安装、VS Code 图形界面仍需在目标电脑按本文执行验收，不能用同机隔离演练替代。

软件来自 [PowerShell 官方发布](https://github.com/PowerShell/PowerShell/releases/tag/v7.6.6)、[Microsoft VC++ 官方下载](https://learn.microsoft.com/en-us/cpp/windows/latest-supported-vc-redist)、[VS Code 官方 Windows 安装](https://code.visualstudio.com/docs/setup/windows) 和 [Node.js 官方下载](https://nodejs.org/en/download)。具体文件、来源 URL 和 SHA256 记录在 delivery-manifest.json 中，不需要重新访问这些网站才能使用本包。
