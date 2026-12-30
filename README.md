<h1 align="center">
  <img src="docs/readme/hero.webp" width="100%" alt="ManTou 馒头 AI。小米 15 真机上的聊天首页和生成的计算器">
</h1>

<p align="center">
  ManTou 是一款 Android 智能体。接入自己的模型，在手机上对话、生成可交互的网页小应用，并用内置 Linux 工作区管理项目和运行脚本。
</p>

<p align="center">
  <a href="https://github.com/Zhendon-06/ManTou/releases/download/v2.0.1/ManTou-v2.0.1.apk"><strong>下载 APK</strong></a>
  &nbsp;·&nbsp; <a href="#真机演示">真机演示</a>
  &nbsp;·&nbsp; <a href="#快速开始">快速开始</a>
  &nbsp;·&nbsp; <a href="#使用场景">使用场景</a>
</p>

<p align="center">
  Android 8.0+ &nbsp;·&nbsp; <a href="#从源码构建">源码构建</a> &nbsp;·&nbsp; <a href="https://github.com/Zhendon-06/ManTou/releases">版本记录</a> &nbsp;·&nbsp; <a href="https://github.com/Zhendon-06/ManTou/issues">反馈问题</a>
</p>

## 真机演示

> 生成一个应用：做一个简洁的计算器，支持加减乘除，使用中文界面。

点击聊天首页的「开始任务」发送上面的需求。ManTou 会规划项目、写入文件，并把执行进度和验收结果显示在聊天里。这个示例通过了 **9 项验收用例**。在手机上打开生成的计算器，输入 `23 × 7` 得到 `161`。

<p align="center">
  <a href="docs/readme/workflow.webp"><img src="docs/readme/workflow.webp" width="100%" alt="计算器生成的三个阶段。发送需求，查看项目文件及 WebView 自测，打开计算器试算"></a>
</p>

<p align="center">
  <sub>小米 15 调试版实拍 · 放大查看 <a href="docs/readme/generation.webp">执行记录</a>、<a href="docs/readme/acceptance.webp">验收与发布结果</a> 或 <a href="docs/readme/calculator.webp">计算器成品</a></sub>
</p>

通过验收后，小应用会出现在 ManTou 桌面。可以从桌面重新打开，回到聊天提出修改需求，或从小应用页面导出项目 ZIP。

## 快速开始

1. **安装应用。** 下载 APK 后在 Android 设备上安装。发布包的版本信息见 [v2.0.1 发布说明](https://github.com/Zhendon-06/ManTou/releases/tag/v2.0.1)。
2. **添加模型。** 从聊天左上角打开菜单，进入「设置 → 模型配置」。填写服务名称、Base URL 和 API Key，选择接口格式，然后拉取模型列表。
3. **开始对话。** 选中一个模型，回到聊天页发送消息。要生成小应用，点击「开始任务」再描述需求。

| 接口格式 | 填写方式 |
| --- | --- |
| OpenAI Chat Completions 兼容接口 | 选择 OpenAI 兼容格式，填写服务的 Base URL 和 API Key |
| Anthropic Messages 兼容接口 | 选择 Anthropic 兼容格式，填写服务的 Base URL 和 API Key |

Base URL 可使用服务根地址、带 `/v1` 的地址或完整请求端点。普通聊天和应用生成使用当前选中的模型。配置多个模型后，可以从聊天输入区直接切换。

## 使用场景

### 多轮对话与资料查找

<p align="center">
  <a href="docs/readme/chat.webp"><img src="docs/readme/chat-controls.webp" width="530" alt="ManTou 聊天输入区。上方是 Linux 工作区和 Shell，底部有语音、模型切换、上下文圆环和附件入口"></a>
</p>

- **连续提问**。支持流式回复、Markdown、图片附件和 MiMo 语音转文字，可搜索和归档历史会话。
- **看图生成应用**。选择支持图片的模型，一次最多分析 4 张图。只发界面截图或手绘原型时，馒头会尝试推断功能、布局和交互。用途不清楚时会先追问。也可以写「按第一张图做页面，用第二张图当封面」，选中的素材会随项目导出。只想看图问答时，直接写明问题即可。
- **查看上下文**。点击输入区旁的圆环查看 Token 用量，调整上下文阈值和应用验收策略。
- **随对话切换工作目录**。从输入区选择目录和模型，也可以从首页打开长期记忆。

在「设置 → 联网搜索」开启网页和图片查询。ManTou 会结合当前消息和最近的对话判断是否查询，追问时可以沿用上文主题。网页搜索使用 Tavily，图片搜索使用 Wikimedia Commons。下载到小应用项目的图片及其署名随 `assets/search/` 一起导出。[Tavily 免密钥说明](https://www.tavily.com/blog/give-nanoclaw-a-live-view-of-the-web-with-tavily-no-api-key-required) · [Wikimedia Commons 图片接口](https://www.mediawiki.org/wiki/API:Imageinfo)

> 试试「查一下 Android WebView 官方文档里对文件访问的建议，整理成一份检查清单。」

### 用手机管理项目与运行脚本

<p align="center">
  <a href="docs/readme/linux-workspace.webp"><img src="docs/readme/linux-workspace.webp" width="100%" alt="小米 15 真机中的 Linux 工作区和应用内 Shell。Shell 输出 Python 版本、计算结果 42 和退出码 0"></a>
</p>

工作区文件、生成项目的草稿和已发布版本存放在持久的 ext4 磁盘上。可以浏览和导入文件，或长按文件导出副本。聊天中选定工作目录后，Agent 可以围绕该目录处理文件。[工作区原图](docs/readme/workspace.webp) · [Shell 原图](docs/readme/shell.webp)

从输入区打开 **Shell**，在内置的 Alpine Linux 环境里运行命令。真机演示使用下面这条命令查看目录、打印 Python 版本并计算求和。

```sh
pwd && python3 --version && python3 -c "print(sum([8, 13, 21]))"
```

手动 Shell 可运行内置的 Python、SQLite 和 BusyBox。设置里的「Linux 脚本执行」控制 Agent 能否调用脚本。脚本执行环境在独立启动的虚拟机内运行，成功后提交磁盘更改，执行上限为 45 秒。[Alpine Linux 软件包](https://gitlab.alpinelinux.org/alpine/aports/-/tree/3.23-stable) · [v86](https://github.com/copy/v86/tree/315b2b0)

## 网页应用如何运行

```mermaid
flowchart LR
    Chat["聊天需求"] --> Plan["模型规划项目"]
    Plan --> Draft["写入项目草稿"]
    Draft --> Verify["独立 WebView 验收"]
    Verify -->|通过| Release["发布版本"]
    Release --> Desktop["ManTou 桌面"]
    Release --> Export["导出 ZIP"]
```

项目计划记录入口文件和资源，生成流程据此读写项目。验收在独立 WebView 内运行，工具调用使用模拟结果。发布后，Android 用 WebView 打开已验收的版本，后续修改会在项目草稿中继续。

网页通过 `window.MantouApp` 调用剪贴板、相机、录音、语音播报、通知、闹钟、日历和存储。能力取决于系统版本、应用权限和设备支持。各小应用的存储、照片和录音使用各自的 Android 私有数据。[Tool 开发指南](docs/tool-development.md)

## 从源码构建

用 Android Studio 打开仓库，安装 **Android SDK 37**。项目在 JDK 21 上验证构建。默认启用 `withLinuxRuntime=true`，首次准备 Linux 构建资产需要 Python 3、Node.js 24 和网络。

```bash
git clone https://github.com/Zhendon-06/ManTou.git
cd ManTou
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

Windows 下使用 `gradlew.bat :app:assembleDebug :app:testDebugUnitTest`。Debug APK 输出到 `app/build/outputs/apk/debug/`，也可以在 Android Studio 里直接运行 `app`。

| 模块 | 职责 |
| --- | --- |
| [app](app) | Android 界面、模型接入、生成任务、WebView 和 Linux 运行时 |
| [core-database](core-database) | Room 数据库与会话、消息等本地持久化 |
| [core-markdown](core-markdown) | 聊天消息的 Markdown 解析和渲染 |
| [tool-ksp](tool-ksp) | 使用 KSP 生成 Tool 注册表及接口说明 |

可选的端侧意图识别模型可以本地导出。缺少该模型资产时，应用使用本地规则，必要时调用已配置的模型。[m3e-small 导出说明](app/src/main/assets/embedding/m3e-small/README.md) · [生成质量路线图](docs/generated-app-quality-roadmap.md)
