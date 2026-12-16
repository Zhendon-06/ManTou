<h1 align="center">ManTou · 馒头 AI</h1>

<p align="center">在 Android 上连接自己的 AI 模型，把一句需求做成可以打开、修改和分享的网页小应用。</p>

<p align="center">
  <a href="https://github.com/Zhendon-06/ManTou/releases/download/v2.0.1/ManTou-v2.0.1.apk"><strong>下载 APK</strong></a>
  · <a href="https://github.com/Zhendon-06/ManTou/releases/tag/v2.0.1">v2.0.1 发布说明</a>
  · <a href="#从源码构建">从源码构建</a>
  · Android 8.0+
</p>

## 真机演示

在聊天里输入「生成一个应用：做一个简洁的计算器，支持加减乘除，使用中文界面」。ManTou 规划并写入项目文件，随后在 WebView 里验收。这个示例通过了 9 项验收用例，打开成品后按下 `23 × 7`，屏幕显示 `161`。

<p align="center">
  <img src="docs/readme/chat.webp" width="226" alt="ManTou 聊天首页，底部可切换模型、选择 Linux 工作区或打开 Shell">
  <img src="docs/readme/generation.webp" width="226" alt="计算器生成过程中，聊天页显示任务步骤和调用记录">
  <img src="docs/readme/calculator.webp" width="210" alt="在 ManTou 中运行生成的计算器，23 乘以 7 显示结果 161">
</p>

<p align="center"><sub>小米 15 真机截图 · 聊天入口 → 生成过程 → 运行应用</sub></p>

通过验收后，小应用会出现在 ManTou 桌面。你也可以回到聊天继续修改，或从小应用页面导出项目 ZIP。截图使用真机上已安装的调试版，下载链接指向 GitHub 发布包。

## 快速开始

1. 安装 [ManTou v2.0.1](https://github.com/Zhendon-06/ManTou/releases/tag/v2.0.1)，或从当前源码构建。
2. 打开「设置 → 模型配置」，填写自己的模型服务地址、接口格式和 API Key，拉取列表并选中模型。
3. 回到聊天页发送消息，或点击「开始任务」，输入想生成的小应用。

支持 **OpenAI Chat Completions** 和 **Anthropic Messages** 兼容接口。Base URL 可填服务根地址、`/v1` 或完整的聊天端点。聊天与应用生成共用当前选中的模型。

## 能做什么

| 功能 | 用法 |
| --- | --- |
| AI 对话 | 流式回复、Markdown 渲染、图片附件和 MiMo 语音转文字。可切换模型，搜索或归档历史会话。 |
| 生成网页小应用 | 根据自然语言规划和生成多文件项目，查看任务进度，在应用内验收和预览。支持发布到 ManTou 桌面和 ZIP 导出。 |
| 联网查资料 | 在「设置 → 联网搜索」开启。网页搜索使用 Tavily，图片搜索使用 Wikimedia Commons。生成任务可以保存可复用图片及其署名信息。 |
| 本地 Linux 工作区 | 在 Android 里浏览、导入和导出工作区文件，也可以打开 Shell，离线运行 Python 或 Shell 命令。 |
| 上下文与外观 | 在输入区查看 Token 用量、调整上下文阈值和验收策略。支持默认壁纸和自定义壁纸。 |

联网搜索开启后，ManTou 会结合最近的对话判断是否需要查询。Tavily 支持免密钥搜索，也可以在设置里填写自己的 API Key。生成任务下载的 Wikimedia Commons 图片和署名文件保存在项目的 `assets/search/`，随项目一起导出。[Tavily 免密钥说明](https://www.tavily.com/blog/give-nanoclaw-a-live-view-of-the-web-with-tavily-no-api-key-required) · [Wikimedia Commons 图片接口](https://www.mediawiki.org/wiki/API:Imageinfo)

## Linux 工作区

<p align="center">
  <img src="docs/readme/workspace.webp" width="226" alt="ManTou 的 Linux 工作区文件列表">
  <img src="docs/readme/shell.webp" width="226" alt="小米真机上的 ManTou Linux Shell 运行 Python">
</p>

<p align="center"><sub>浏览持久化目录 · 在应用内运行 Python，实际输出 42</sub></p>

带 Linux 运行环境的构建会在本地准备一块持久的 ext4 磁盘。工作区文件、项目草稿和发布版本都保存于此。选择聊天输入区的工作目录后，Agent 可在该目录处理文件。设置中的「Linux 脚本执行」控制 Agent 是否能执行脚本，手动操作可直接打开 Shell。

工作区从 Alpine Linux 快照恢复，使用 v86 运行。来宾内置 Python 标准库、SQLite 和 BusyBox Shell。脚本任务在独立启动的虚拟机内执行，成功后提交磁盘更改，执行上限为 45 秒。[Alpine Linux 软件包](https://gitlab.alpinelinux.org/alpine/aports/-/tree/3.23-stable) · [v86](https://github.com/copy/v86/tree/315b2b0)

## 网页应用如何运行

生成任务先规划项目，再分步读写和验收文件。项目草稿和已发布版本分开保存。Android 用 WebView 实际运行小应用，生成阶段则在独立的 WebView 里验收并模拟工具结果。

网页可通过 `window.MantouApp` 使用剪贴板、相机、录音、语音播报、通知、闹钟、日历和存储。可用能力取决于系统版本、应用权限和设备支持。小应用的存储、照片和录音使用各自的 Android 私有数据。[Tool 开发指南](docs/tool-development.md)

## 从源码构建

用 Android Studio 打开仓库，安装 Android SDK 37。项目在 JDK 21 环境验证构建。仓库默认启用 `withLinuxRuntime=true`，首次准备 Linux 构建资产需要 Python 3、Node.js 24 和网络。

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

Windows 下使用 `gradlew.bat :app:assembleDebug :app:testDebugUnitTest`。Debug APK 输出到 `app/build/outputs/apk/debug/`。也可以在 Android Studio 里直接运行 `app`。

| 模块 | 职责 |
| --- | --- |
| [app](app) | Android 界面、模型接入、生成任务、WebView 和 Linux 运行时 |
| [core-database](core-database) | Room 数据库与会话、消息等持久化 |
| [core-markdown](core-markdown) | 聊天消息的 Markdown 解析和渲染 |
| [tool-ksp](tool-ksp) | 使用 KSP 生成 Tool 注册表及接口说明 |

可选的端侧意图识别模型可按说明导出。缺少模型资产时，应用使用本地规则，必要时调用已配置的模型。[m3e-small 导出说明](app/src/main/assets/embedding/m3e-small/README.md)
