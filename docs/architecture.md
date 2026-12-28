# 架构说明

## 总览

```text
shared/default-config.json ──┬─ sync ─► packages/core/src/generated/default-config.js
                             ├─ sync ─► apps/android/app/src/main/assets/default-config.json
                             └─ sync ─► Android test resources
shared/fixtures/matching-cases.json ─┬─► packages/core/test/core.test.mjs
                                      └─ sync ► apps/android/.../RuleEngineTest.kt

Web:    popup.js ──storage.local──► content.js ──► adapter selectors ──► matchText ──► hidden card + placeholder
                    ▲                    │  ▲                                          │ 显示 / 误伤
                    │                    │  └──────── allow 示例写回 storage.local ◄───┘
                    └─ examples UI       └─ QP_STATS ─► background.js badge

Android: MainActivity ──RuleStore──► SharedPreferences ──broadcast──► ScreenFilterService
       ▲                                                                  │
       │                                                 accessibility tree
       │                                                                  ▼
       │                                       OcclusionPlanner ──► OverlayController ──► 「清屏 N」chip
       │                                                                                          │ 点按
       └──────────── allow 示例 ◄── FeedbackActivity ◄──── FeedbackSession ◄────────────────────┘
```

## 共享规则与配置

`shared/default-config.json` 包含两类信息：

- `targets`：应用/站点元数据、网页域名、安卓包名；
- `groups`：内置话题分组的 `words`（高置信字面词）和 `rules`（语境规则：`any` / `all` / `none`）。
- `feedback.examples`：用户在本机添加的 `block` / `allow` 示例，最多 200 条。

运行时配置（`AppConfig`）额外包含总开关 `enabled`、每个 target 的布尔状态 `targetStates`、`feedback` 示例，以及始终排在最后的 `custom` 分组。`normalizeConfig` 负责校验与清理，`mergeWithDefaults` 负责升级合并：内置分组按 spec 顺序排列，采用当前版本的词表和语境规则（因此旧版内置词里后来改成语境规则的词会被迁移），保留已保存的开关、示例和未知/扩展分组，`custom` 始终在最后。

匹配前统一归一化：

1. Unicode NFKC（全角转半角）；
2. 转小写（Locale.ROOT，仅影响拉丁字符）；
3. 去掉零宽字符、空白以及 `· • ・ - _ — – / \ |` 等常见插入分隔符。

语境规则判定：`any` 为空或至少一个词出现；`all` 中每个内层数组至少一个词出现；`none` 中任一出现即放行该规则。两套引擎均先编译配置一次，预计算规则归一化文本和示例的字符二元组集合，再逐卡片匹配。

最终判定顺序：

1. 总开关关闭 / 目标未启用 / 文本为空 → 不屏蔽；
2. **误伤示例优先**：取 `allow` 示例的最大余弦相似度，若 ≥ 0.42 且不低于 `block` 示例分数超过 0.04，则放行（覆盖关键词命中）；
3. 按分组顺序、组内先 `words` 后 `rules`，返回第一个命中；
4. 没有规则命中时，若 `block` 示例相似度 ≥ 0.38 且高出 `allow` 至少 0.08，返回「类似你的屏蔽示例」；
5. 否则不屏蔽。

两套引擎（JS / Kotlin）对同一夹具必须返回完全相同的 `word` 或 `null`。

## 网页端

- `content.js` 只在域名匹配 B站/知乎时初始化，按 `adapters.js` 的 `cardSelectors` 收集候选节点；若候选节点是另一个候选的祖先，只处理最外层，避免重复计数。
- 每张卡片取 `innerText` 的前 6000 字符；命中后加 `data-qingping-hidden="1"`，由 `content.css` 设为 `display:none !important`，并在卡片后插入带 Shadow DOM 的占位条「清屏已折叠 · 命中…」。
- 占位条提供「显示」和「误伤」：「显示」只把该节点加入当前页面的 `revealed` 弱集合，配置变化或刷新后重新评估；「误伤」调用 `appendFeedbackExample(config, cardText, 'allow')` 写入 `storage.local`，随后触发 `storage.onChanged`，用新示例编译并重扫，相似卡片自动放行。
- `MutationObserver` 监听 `childList + subtree + characterData`，130ms 合并扫描。站点改版或配置变更后，如果卡片不再命中，会移除隐藏属性恢复显示。
- 内容脚本把当前页面折叠数量 `QP_STATS` 发给 service worker，后者更新工具栏角标；`tabs.onUpdated` 加载新页面时清零。
- `popup.js` 的读写都走 `storage.local`；配置变更触发 `storage.onChanged`，已打开标签页无需刷新即可重扫。预览模式（`popup.html?preview=1`）用固定状态渲染截图，不涉及真实页面。

## 安卓端

### 服务生命周期

`ScreenFilterService.onServiceConnected` 读取共享 spec 与本地配置，编译 `CompiledEngine`，附加不可触摸的 `TYPE_ACCESSIBILITY_OVERLAY` 容器，并注册仅应用内可见的配置广播。`onAccessibilityEvent` 记录前台包名：

- 包名属于已启用 target 且总开关打开：110ms 合并调度一次扫描；
- 其他应用、未启用 target、总开关关闭：立即清除遮罩。
- 非窗口切换的内容/滚动事件如果来自其他包（键盘、SystemUI 时钟等）直接忽略，避免它们把当前信息流误判为已切走。
- 本应用（设置页或反馈页）进入前台时立即移除旧遮罩和悬浮按钮，防止残留矩形盖住自己的界面。

`MainActivity` 每次保存配置后发 `com.qingping.app.CONFIG_CHANGED`（限定本应用包名）；服务重读配置并重扫。`onDestroy` 注销广播、移除遮罩与回调。

### 从节点到遮罩矩形

1. 从 `rootInActiveWindow` DFS 展平为 `ScreenNode(text, className, bounds, parent, visible)`，限制 2500 个节点、42 层，避免异常界面拖垮主线程。
2. `OcclusionPlanner.plan` 对可见、面积非零、与屏幕相交的节点调用 `matchText`。
3. 命中节点向上提升到「最大的仍像卡片」的祖先：
   - 祖先类名不能是 `RecyclerView / ListView / ScrollView / NestedScrollView / ViewPager / HorizontalScrollView / LazyLayout`；
   - 高度不得超过屏幕高度的 62%；
   - 宽度至少屏幕宽度的 72%，高度至少 72dp。
   一旦祖先高度超过上限即停止，防止遮住整个信息流。
4. 矩形裁剪到屏幕，按边界去重；被其他候选矩形包含的矩形被移除；最多 64 个。
5. `OverlayController` 在 `FrameLayout` 中为每个矩形添加不透明圆角标签「已屏蔽 · 关键词」，颜色跟随系统深/浅色。整个 overlay 设 `FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`，不参与触摸与无障碍树，不拦截滑动。
6. 有遮罩时，另加一个 `WRAP_CONTENT` 的可触摸小悬浮按钮「清屏 N」（`TYPE_ACCESSIBILITY_OVERLAY`，`FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCH_MODAL`），只占小块区域，不拦截其他位置的滚动。点按启动 `FeedbackActivity`，展示 `FeedbackSession.items` 快照；每条可点「误伤，恢复」，调用 `RuleEngine.appendFeedbackExample(..., "allow")` 保存，随后服务收到配置广播并重扫放行。

### 纯逻辑与 Android 依赖的边界

`RuleEngine` 与 `OcclusionPlanner` 不依赖 Android 类，因此可以在 JVM 单测中直接跑；`ScreenFilterService` 只负责无障碍事件、树读取和调度；`OverlayController` 只负责 WindowManager、绘制与悬浮按钮；`FeedbackActivity` 只读取内存快照并写入本地示例。这让平台相关代码尽量薄，规则与几何行为可回归。

## 权限与失败模式

- Web 扩展：`storage` + B站/知乎站点访问；没有 `<all_urls>`，没有远程脚本，没有 `unsafe-eval`。
- Android：无 `INTERNET`；无障碍服务只读屏幕文字/边界，不执行手势，不点击按钮；遮罩依赖服务存活。
- 站点选择器失效：卡片不会被隐藏，不会误隐藏页面其他区域；更新 `adapters.js` 后重新加载扩展即可。
- 安卓 OEM 杀后台：服务被杀后遮罩消失，重新开启服务或加入电池白名单即可；不会影响 App 数据。
- 示例学习是本机字符二元组相似度，不是语义模型；极短标题、大量不同主题共用常见词时可能误判，因此示例上限 200 条且可逐条移除。
- 配置损坏：读取失败时回退到默认配置；Android 不会崩溃，Web 会清理并使用默认值。
