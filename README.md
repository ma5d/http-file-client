# HTTP File Client

一个使用 JavaFX 编写的桌面 `.http` / `.rest` 文件客户端，界面参考 JetBrains HTTP Client 和 httpYac UI。

JavaFX 三栏工作区。使用 JDK 21、Maven 3.9 构建：`mvn package`。Windows 发布版使用 jpackage 自带的 Java 运行时，不依赖系统默认 Java。点击顶部目录切换工作区，Ctrl+S 保存，Shift+Alt+F 格式化 JSON，Ctrl+Enter 执行。执行不会弹出确认框；有未保存修改时会自动保存。每个请求的最后一次响应会保存到当前用户的 `.http-file-client/responses.json`，点击请求块或下次启动时自动恢复对应结果。examples 下的示例需要自行准备本地接口。

## `hfc://` 浏览器协议

Windows 上可以注册自定义协议，让浏览器直接打开请求文件：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/register-hfc-protocol.ps1 `
  -ExePath 'D:\path\to\HTTP File Client.exe'
```

协议参数与网页端一致，直接传递原始值，不做 URL 编码：

```text
hfc://open?folder=D:\work\api&file=sample.http&name=login
```

`folder` 是工作区目录，`file` 是文件名或相对路径，`name` 是文件内部的请求名称。程序只接受 `.http` 和 `.rest` 文件，并会把 `name` 对应的请求定位到编辑器中。

选择引擎后可分别配置可信启动文件的绝对路径，留空时从 PATH 查找。引擎、路径、超时以及 ijhttp 专用 JAVA_HOME 由 Java Preferences 按系统用户保存。不会自动切换引擎重试，以免重复发送写请求。

- JetBrains ijhttp（默认）：从 https://www.jetbrains.com/ijhttp/download/ 单独获取。选择发行包的启动文件，并根据版本设置 JAVA_HOME。当前官方 ZIP 文档要求 JDK 25+。使用 `-L VERBOSE`，环境名通过 `--env` 传递。未自动指定私有环境文件。
- httpYac：选择 `httpyac.cmd` 或 PATH 中的 `httpyac`。调用 `send <file> --line N --json --no-color`，需要本机 Node.js。按光标位置执行当前请求，可查看 Body、Headers 和 Raw。

ijhttp 执行整个文件，包括其请求和脚本，结果显示在 Raw。只运行受信任的文件。输出是 CLI 合并的标准输出和错误流，最多显示前 1 MiB，可能包含敏感信息。退出码是进程退出码。取消或超时会尝试终止进程树，无法撤销已发出的请求。

`mvn test` 执行参数、超时和取消测试。传入 `-Dhttpyac.test=启动文件绝对路径` 启用本地回环集成测试。
