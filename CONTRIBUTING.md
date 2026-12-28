# 参与贡献

欢迎修 bug、补站点适配器、改词表和文档。提 PR 前请先确认下面的约定。

## 开发流程

1. Fork 仓库并开分支：`feat/adapter-weibo`、`fix/zhihu-selector` 等。
2. 改共享规则后运行 `npm run sync:shared`，把生成的 Web / Android 文件一并提交。
3. 运行并确认以下检查通过：

   ```bash
   npm run sync:check
   npm test
   npm run build
   npm run package:extension
   # 可选，需本机 Chrome/Edge
   npm run smoke:web
   ```

   ```bash
   cd apps/android
   ./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
   ```

## 改规则

- 唯一规则源是 `shared/default-config.json`；不要手改 `packages/core/src/generated/` 或 `apps/android/.../assets/default-config.json`、`src/test/resources/` 里的同步副本。
- 新增敏感词请说明它针对哪类引战/对立表达，尽量给出正反例，避免单字、常见正常词或地域/职业等无关标签。
- 容易歧义的词优先写成语境规则：`any` / `all` / `none`；不要直接放进 `words`。内置分组由 spec 管理，升级时会整体采用新版词表与语境规则，用户对分组的开关保持不变。
- 改动示例学习或规则判定时，请同时更新 JS 与 Kotlin 两套引擎，并在 `shared/fixtures/matching-cases.json` 增加跨端一致用例。
- 新增匹配行为时，同步更新 `shared/fixtures/matching-cases.json`，让 JS 与 Kotlin 引擎同时通过。
- `targets` 的 `id` 是持久化键，发布后不要改名；要下线应用可保留 id 并加迁移说明。

## 加站点

- 网页端适配器只放 `hostPattern` 与 `cardSelectors`；优先使用语义稳定的容器 class，不要使用 `:has()` 之外依赖具体文案的选择器，也不要把 `body`、评论项、回答正文设为卡片。
- 安卓端只加 `androidPackages`；若卡片层级特殊，在 `OcclusionPlannerTest` 加回归样本。
- 同步更新 `apps/extension/build.mjs` 的 `HOST_MATCHES`、README 的支持矩阵和隐私说明里的权限范围。

## 代码风格

- 遵循 `.editorconfig`；Kotlin 4 空格，JS/JSON/Markdown 2 空格。
- 不要提交 `keystore.properties`、`*.p12`、`*.jks`、`*.keystore` 或任何签名密码；发布签名只能通过环境变量 `QINGPING_KEYSTORE_*` / `QINGPING_KEY_*`、`QINGPING_KEYSTORE_PROPERTIES` 或 GitHub Actions Secrets 注入。详见 [docs/release-signing.md](docs/release-signing.md)。
- 不引入遥测、广告、远程配置或默认联网；任何网络能力变更必须先讨论隐私影响。
- 界面文案用简体中文；重要开关要能被 TalkBack / 屏幕阅读器读出用途。
- 提交信息建议使用 `feat: ...`、`fix: ...`、`docs: ...` 等前缀，一个 PR 聚焦一件事。

## 提 Issue

站点改版导致失效时，请附：页面 URL 类型（首页/搜索/热榜/动态）、截图或脱敏后的 DOM 片段、命中的示例标题、浏览器或安卓系统版本。请勿提交账号 Cookie、手机号或未脱敏的隐私内容。
