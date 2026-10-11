# 离线环境补全与交付验证

2026-10-10：按用户要求，除允许在 VS Code 中下载的扩展外，把当前版本安装、运行及构建所需的软件和项目依赖一并装入完整交付包。只复制一个完整 ZIP 即可带走。

## 包含内容

| 内容 | 版本或范围 | 包内位置 |
| --- | --- | --- |
| PowerShell x64 安装程序 | 7.6.6 | prerequisites |
| Microsoft Visual C++ x64 运行库 | 官方当前 v14 完整安装程序 | prerequisites |
| Node.js x64 安装程序，含 npm | 24.21.0 LTS | prerequisites |
| VS Code x64 用户安装程序 | 1.141.0 | prerequisites |
| Java JDK / MySQL / Caddy | 21.0.12.1+1 / 8.4.11 / 2.11.7 | installer 内安装 ZIP 的 .tools/downloads |
| Maven | 3.9.11 | devtools/maven.zip |
| Maven 构建依赖和插件 | 随包 backend/pom.xml 对应缓存 | devtools/maven-repository.zip |
| npm 依赖缓存 | 随包 package-lock.json，Windows x64 | devtools/npm-cache.zip |
| 数据、账号、源码与说明 | 沿用已验收数据快照；更新启动工具和说明 | installer、source 与顶层指南 |

不在当前源码构建流程中的 Git、Docker、Python、Visual Studio C++ 开发工具无需安装；VS Code 扩展由用户按约定从编辑器安装。Windows 10/11 本身及系统更新不属于项目软件包。

## 验证结果

- PowerShell、Node.js、VS Code 和 VC++ 四个安装程序均通过 Windows Authenticode 数字签名验证；发布者为 Microsoft Corporation 或 OpenJS Foundation。
- PowerShell、Node.js、VS Code 与官方提供的 SHA256 相符。VC++ 来自微软官方 HTTPS 地址，校验微软签名并记录下载文件 SHA256；不把本地计算的值描述成官方公布的值。来源见 offline-installers-verification.json。
- 在 D 盘独立目录解压原含数据安装 ZIP，实际从包内归档提取 Java、MySQL、Caddy，三者版本命令正常。
- 新建源码目录、独立 Maven 仓库和 npm 缓存，使用 Node.js 24.21.0 完成离线构建。Maven 使用 `-o`，npm 使用 `ci --offline --no-audit --no-fund`；额外设置不可用的 HTTP/HTTPS 代理以防代理下载回退，未修改电脑网络或防火墙。
- 后端重新编译 50 个业务源文件、10 个测试源文件并生成 JAR；前端离线安装 73 个包，Vue 类型检查及 Vite 构建通过。本轮未执行后端集成测试，也没有启动或修改业务数据库。
- Prepare/Build 自动生成本机 Maven settings 和工作区 JDK/仓库路径；生成的 XML、离线标志和缓存目录已检查。VS Code 图形界面的实际导入未在本轮点击验收。
- 默认不允许联网补包；缺少离线依赖或版本清单不匹配时明确报错。将来新增或升级依赖需重新准备缓存，或者明确选择 `-AllowOnline`。
- 数据安装 ZIP 的 SHA256 仍为 `5939494AB23A2A271ABC339832D1F3415493BCECEB0162F5134967E257058C2A`，账号初始化和数据内容未变。

构建结果见 offline-build-verification.json。最终完整包及源码包采用逐文件 SHA256 验证；交付 ZIP 外的 source-delivery-verification.json 记录最终结果，避免循环哈希。

本机未执行这四个 MSI/EXE 来覆盖用户已有软件；安装程序校验和离线源码构建不能替代另一台实体 Windows 电脑的安装验收。目标电脑按《换电脑操作指南》安装即可，若安装程序要求重启应先完成重启。

官方来源：[PowerShell](https://github.com/PowerShell/PowerShell/releases/tag/v7.6.6)、[Node.js](https://nodejs.org/en/download)、[VS Code](https://code.visualstudio.com/docs/setup/windows)、[VC++](https://learn.microsoft.com/en-us/cpp/windows/latest-supported-vc-redist)。Java 扩展的离线选项见 [vscode-java 官方设置说明](https://github.com/redhat-developer/vscode-java)。
