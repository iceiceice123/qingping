# 清屏 · QingPing

> 把不想看的话题，留在屏幕之外。

[![CI](https://github.com/iceiceice123/qingping/actions/workflows/ci.yml/badge.svg)](https://github.com/iceiceice123/qingping/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/iceiceice123/qingping?display_name=tag)](https://github.com/iceiceice123/qingping/releases)
[![License: MIT](https://img.shields.io/badge/license-MIT-1e6b5c.svg)](LICENSE)

**清屏**是一个本地运行的跨端信息流话题过滤器：网页端用浏览器扩展，安卓端用无障碍服务 + 本地遮罩，首期支持 **哔哩哔哩** 和 **知乎**。不想看的男女对立、性别对立类话题，会按你启用的应用与话题分组自动折叠或遮住。

<img src="docs/preview-web.png" width="360" alt="清屏网页端设置面板预览" />

## 能做什么

- **按应用生效**：B站、知乎各自一个开关，关闭后该应用完全不受影响。
- **按话题生效**：内置 5 个分组、113 个关键词，覆盖「对立议题、阵营黑话、婚恋争议、引战话术、两性情感」；每组独立开关，点开可查看全部词。
- **自定义话题**：最多 100 个自定义关键词，添加/移除立即生效；重复词会被拦截，全角、大小写、空格、零宽字符和常见分隔符统一归一化后再匹配。
- **本地优先**：没有账号、没有服务端、没有统计；网页端只申请 `storage` 权限，安卓端不申请 `INTERNET` 权限。
- **规则同源**：网页与安卓共用 [共享规则](shared/default-config.json)，并跑同一份 [匹配用例](shared/fixtures/matching-cases.json)，防止两端判断漂移。
- **动态信息流**：网页端用 `MutationObserver` 持续处理翻页、懒加载与 SPA 切换；安卓端跟随无障碍事件与滚动事件刷新遮罩。

## 两端对比

| 端 | 支持应用 | 运行形态 | 命中后的实际效果 |
| --- | --- | --- | --- |
| 网页端（Chrome / Edge / Firefox） | 哔哩哔哩、知乎 | Manifest V3 浏览器扩展；设置页在扩展弹窗中 | 命中的信息流/搜索**卡片直接折叠**（不占位）；工具栏角标显示当前页面被折叠的数量 |
| 安卓端（Android 8.0+） | 哔哩哔哩、知乎原生 App | AccessibilityService + `TYPE_ACCESSIBILITY_OVERLAY`，无需 root | 命中的卡片被不透明的「已屏蔽」占位卡**遮住**；不改变 App 布局，可继续滚动，**不会自动点击「不感兴趣」或任何按钮** |

> 屏蔽范围：网页端处理信息流、搜索、热榜与动态中的**整张卡片**；安卓端把命中标题所在的祖先节点提升为卡片区域。评论、私信、通知、回答正文页不在首期范围，避免误伤正常阅读和讨论。

## 安装使用

### 1. 网页端

从 [Releases](https://github.com/iceiceice123/qingping/releases/latest) 下载 `qingping-extension-chrome-v0.1.1.zip`，解压后：

1. Chrome 打开 `chrome://extensions`（Edge 打开 `edge://extensions`），开启右上角「开发者模式」。
2. 点击「加载已解压的扩展程序」，选择解压后**包含 `manifest.json` 的目录**。
3. 打开 [B站](https://www.bilibili.com) 或 [知乎](https://www.zhihu.com)，点击工具栏的清屏图标。
4. 在弹窗里开关应用、开关话题分组、添加自定义关键词；刷新或滚动页面即可持续生效。

Firefox 115+：下载 `qingping-extension-firefox-v0.1.1.zip` 并解压，打开 `about:debugging#/runtime/this-firefox` →「临时载入附加组件」→ 选择 `manifest.json`。临时组件在 Firefox 重启后失效；长期安装需要签名，建议用 Chrome/Edge，或参考下方命令自行打包。

### 2. 安卓端

从 [Releases](https://github.com/iceiceice123/qingping/releases/latest) 下载 `qingping-android-v0.1.1.apk`（正式 release 签名、R8 压缩优化，可直接侧载），或按下方命令自行构建 release 包：

```bash
adb install -r qingping-android-v0.1.1.apk
```

> 如果装过 v0.1.0 的 debug 测试包，需先卸载旧版再安装 v0.1.1：两者签名证书不同，Android 不允许覆盖安装。

首次使用：

1. 打开「清屏」，点「开启无障碍服务」，在系统设置里找到 **清屏 · 话题遮罩服务** 并启用。部分系统会弹出「读取屏幕内容」提示，允许即可。
2. 回到清屏，在「生效的应用」里打开 B站 / 知乎；在「屏蔽话题」里按需开关分组；在「自定义话题」里添加或移除关键词。
3. 打开 B站或知乎刷信息流。命中话题的卡片会被写着「已屏蔽 · 关键词」的本地占位遮住。

Android 厂商可能限制后台服务：若切到其他 App 后遮罩失效，把清屏加入电池优化白名单即可。卸载或在系统无障碍设置里关闭服务会立即移除遮罩。

## 配置说明

### 配置在哪里

- 网页端：当前浏览器的 `chrome.storage.local`（Firefox 对应 `storage.local`）的 `qingpingConfig` 键；只在本机，不同设备不自动同步。用弹窗底部「导出配置 / 导入配置」手动迁移。
- 安卓端：应用私有 `SharedPreferences`（`qingping_rules`）；不联网、不上传。
- 两端配置结构一致：

```json
{
  "schemaVersion": 1,
  "enabled": true,
  "targetStates": { "bilibili": true, "zhihu": true },
  "groups": [
    {
      "id": "core",
      "name": "对立议题",
      "description": "直接挑动男女、性别阵营对立的表述",
      "enabled": true,
      "builtin": true,
      "words": ["男女对立", "性别对立"]
    }
  ]
}
```

`groups` 里 `id: "custom"` 的分组保存自定义话题；导入网页端配置时，内置分组会按当前版本补齐新词，同时保留你已保存的开关状态。

### 默认规则边界

默认词表见 [shared/default-config.json](shared/default-config.json)。命中即折叠整张卡片，**会有误伤**：例如「彩礼」也会出现在法律、社会新闻的标题中；「两性情感」分组覆盖恋爱、择偶、婚姻相处与「老公 / 老婆 / 男朋友 / 女朋友」等常见称呼，范围较宽，如果不想屏蔽普通情感内容，可以在设置里单独关闭这个分组。网页端可随时「恢复默认」，安卓端重装或清除应用数据可恢复默认。

## 开发

### 前置条件

- Node.js 22+、npm 10+
- JDK 17、Android SDK（平台 35、构建工具 35.0.0）
- Python 3 + Pillow（仅在重新生成图标时需要）
- 可选：Chrome / Edge（运行端到端冒烟测试）

### 常用命令

```bash
# 安装依赖
npm install

# 规则引擎测试（Node）
npm test

# 构建 Chrome / Firefox 两个版本的扩展
npm run build

# 打扩展 zip 到 release/
npm run package:extension

# 可选：用真实 Chrome 对构建后的 content.js 跑端到端冒烟
npm run smoke:web

# 共享配置改动后，同步到 web 生成文件与 Android 资源
npm run sync:shared

# 校验共享配置没有漂移
npm run sync:check
```

安卓端（debug 构建，无需签名材料）：

```bash
cd apps/android

# Linux / macOS
./gradlew testDebugUnitTest assembleDebug

# Windows
gradlew.bat testDebugUnitTest assembleDebug
```

APK 输出：`apps/android/app/build/outputs/apk/debug/app-debug.apk`。Android 工程需要 `ANDROID_HOME` 指向已安装 SDK 35 的目录；首次构建由 Gradle Wrapper 自动下载 Gradle 8.9。

### Android 正式签名构建

release 构建优先从四个环境变量读取签名材料；没有签名材料时 `assembleRelease` 只会生成不可分发的 `app-release-unsigned.apk`。

```bash
cd apps/android

# Linux / macOS（密码从密码管理器注入，不写进仓库）
export QINGPING_KEYSTORE_FILE=/secure/path/qingping-release.p12
export QINGPING_KEYSTORE_PASSWORD='<store password>'
export QINGPING_KEY_ALIAS=qingping
export QINGPING_KEY_PASSWORD='<key password>'
./gradlew testDebugUnitTest lintRelease assembleRelease
```

```powershell
# Windows PowerShell
$env:QINGPING_KEYSTORE_FILE = "C:\secure\qingping-release.p12"
$env:QINGPING_KEYSTORE_PASSWORD = "<store password>"
$env:QINGPING_KEY_ALIAS = "qingping"
$env:QINGPING_KEY_PASSWORD = "<key password>"
.\gradlew.bat testDebugUnitTest lintRelease assembleRelease
```

也兼容 `keystore.properties`（`QINGPING_KEYSTORE_PROPERTIES` 或模块目录下），但密码会明文落盘，只建议临时使用。签名后的 APK 输出：`apps/android/app/build/outputs/apk/release/app-release.apk`（release variant，启用 R8 与资源压缩）。

Release 工作流通过仓库 Secrets `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` 注入签名材料，并在上传前用 `apksigner verify` 校验签名。公钥证书见 [docs/qingping-release-cert.pem](docs/qingping-release-cert.pem)，保存与备份方案见 [docs/release-signing.md](docs/release-signing.md)。

### 目录结构

```text
qingping/
├─ shared/
│  ├─ default-config.json          # 单一规则源：应用 + 内置话题分组
│  └─ fixtures/matching-cases.json # JS / Kotlin 共用的匹配测试夹具
├─ packages/core/                  # @qingping/core：JS 规则引擎
├─ apps/extension/                 # 浏览器扩展（esbuild 打包）
│  ├─ src/adapters.js              # B站 / 知乎的卡片选择器
│  ├─ src/content.js               # 折叠与 MutationObserver
│  └─ src/popup.*                  # 设置面板
├─ apps/android/                   # Android 工程（Kotlin）
│  └─ app/src/main/java/com/qingping/app/
│     ├─ RuleEngine.kt             # Kotlin 规则引擎（与 JS 对齐）
│     ├─ RuleStore.kt              # 本地配置持久化
│     ├─ ScreenFilterService.kt    # 无障碍事件 → 扫描
│     ├─ OcclusionPlanner.kt       # 纯逻辑：文本节点 → 卡片矩形
│     ├─ OverlayController.kt      # TYPE_ACCESSIBILITY_OVERLAY 绘制
│     └─ MainActivity.kt           # 设置界面
├─ scripts/                        # 同步、打包、图标、冒烟
├─ docs/                           # 预览图与架构说明
└─ .github/workflows/              # CI 与 Release
```

更细的数据流、权限边界与扩展方式见 [docs/architecture.md](docs/architecture.md)。

## 加一个新应用

### 网页端

1. 在 [shared/default-config.json](shared/default-config.json) 的 `targets` 增加一项（至少包含 `id`、`name`、`shortName`、`mark`、`color`、`description`、`hosts`、`androidPackages`）。
2. 在 [apps/extension/src/adapters.js](apps/extension/src/adapters.js) 增加同名适配器：`hostPattern` 与 `cardSelectors`。选择器只应指向整张信息流/搜索卡片，不要指向评论、正文段落或全页容器。
3. 在 [apps/extension/build.mjs](apps/extension/build.mjs) 的 `HOST_MATCHES` 里加入该站点的匹配模式。
4. 运行 `npm run sync:shared`，补充或复用测试夹具，再跑 `npm test`、`npm run build`、`npm run smoke:web`。

### 安卓端

1. 在 `shared/default-config.json` 的对应 `targets` 项中加入 `androidPackages`（包名可从应用商店页面或 `adb shell pm list packages` 获取）。
2. 运行 `npm run sync:shared`；安卓端无需改匹配引擎或布局，设置页会自动多出该应用的开关。
3. 如果新 App 的卡片层级特殊（例如全屏 `ComposeView` 没有可识别的列表容器），在 `OcclusionPlannerTest` 补充该层级样本并调整宽度/高度阈值。

## 测试与质量

- Web：`npm test` 覆盖默认配置、配置归一化、默认值合并与开关逻辑；Android：`RuleEngineTest` 跑**同一份** `matching-cases.json`，再做配置合并与目标映射测试。
- 安卓矩形规划器：`OcclusionPlannerTest` 覆盖整卡提升、重复命中合并、全屏父节点保护、目标/分组关闭、包含关系去重和自定义词。
- Web 端到端：`npm run smoke:web` 用本地 Chrome 映射域名，加载真实构建产物 `content.js`，验证安全卡片、命中卡片、嵌套卡片、动态插入卡片、自定义词、评论/回答不误伤，以及关闭目标后不隐藏。
- CI 在每次 push / PR 上跑 Web 测试、共享配置漂移检查、扩展打包，以及 Android 单测、Lint、debug 与 unsigned release 构建；Tag 触发的 Release 工作流用加密 Secrets 构建并校验**正式签名 release APK**。

## 已知限制

- 网页端依赖站点 DOM 的 class 选择器；B站/知乎改版后可能需要更新 `adapters.js`，欢迎提 Issue 或 PR。
- 安卓端是无 root 的**视觉遮罩**，被遮住的卡片仍占据原布局位置，信息流里会留下空白占位；它不会改变 App 的推荐算法，也不会自动点击「不感兴趣」。
- 关键词匹配是字面包含（经全半角/大小写/空白归一化），不是语义模型；反讽、谐音、图片中的文字不会被识别，个别正常内容会被误伤。可开关分组或自定义词表调整。
- 首期只覆盖 B站、知乎的卡片型信息流与搜索结果；不处理评论、私信、通知、视频/回答详情正文。
- 安卓端在部分厂商系统上可能被电池优化杀掉，需要手动允许后台运行；网页端各浏览器配置不自动云同步。

## 路线图

- 更多站点适配器：微博、小红书、抖音、贴吧等（按同一 `targets + adapter` 方式接入）。
- 规则包导入/导出与跨端配置二维码。
- 更细的按词开关与可视化误伤反馈。
- Android 平板/横屏布局与多语言。

## 参与贡献

见 [CONTRIBUTING.md](CONTRIBUTING.md)。隐私说明见 [PRIVACY.md](PRIVACY.md)。项目使用 [MIT License](LICENSE)。
