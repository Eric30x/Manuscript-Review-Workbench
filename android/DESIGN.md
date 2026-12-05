# 安卓端设计规范 v2（唯一口径）

> **v2，2026-12-06 生效。** 上一轮在这行写过的「（已弃用）」作废：那份 v2 草案没有落地成 token，
> 实现期两套口径并存反而让人不知道该听谁的。现在以**本文档 + `ui/theme/Theme.kt` 的 token** 为准，
> 详情页 v2（`ui/screens/ArticleDetailScreen.kt`，方案 A「报头 · 台账」）是它的参照实现。

这份文档是 `app/src/main/java/com/newsreview/workbench/ui/` 下所有界面的唯一口径。
改样式先改这里的 token，不要在页面里写裸的 `dp` 和色值。

## v2 相对 v1 的四处改动

1. **分层只剩一条 hairline。** v1 的「白卡 + 1dp 边框」不再用作页面级容器：纸面（正文）没有边框，
   面板（右栏 / 弹层）没有卡片底，栏与栏之间只有一条 `1dp Line` 竖线。`SectionCard` 已改成"一条 hairline + 标题"。
2. **语义色只做文字色。** `Success / Warn / Danger` 不再铺成填充色块，只用于文字、1px 下划线、1px 方点。
   一屏仍然只有一个强调色（`Primary`）。
3. **正文标注用下划线，不用底色块。** 词表命中 / 待核实 / 证据冲突都在正文里以彩色下划线表达，
   文字本身保持正文色；被"定位"到的段落左侧出一条 2dp 主色竖线。（Compose 没有波浪线，
   `待核实` 在样张里用波浪线、在 App 内用琥珀色下划线，这是唯一一处有意的样张/实现差异。）
4. **交互四态写死成 token**（见下「交互四态」），页面里不再各写一套。

同时作废的旧约定：`StatusChip` 的 pill 形态（改为 `StatusWord` 纯文字+语义色）、
`Tag` 的填充色块（改为"文字 + 同色细框"）、`ChannelPickerDialog` 与"发布渠道"（`Channel` 已从前端模型删除，
后端字段保留）。

## 参照来源（2026-12-01 定稿，第二轮：改为 Apple 口径）

| 来源 | 拿了什么 |
| --- | --- |
| `VoltAgent/awesome-design-md` → `design-md/apple/DESIGN.md` | **骨架**：白纸 `#fff` / 羊皮纸 `#f5f5f7` 底、hairline `#e0e0e0`、正文 17px、圆角阶梯 5/8/11/18、单一交互色 Action Blue `#0066cc` |
| 同上 → apple 的「Elevation & Depth」「Brand Gradient」 | **纪律**：阴影只给"真的浮在内容之上"的层；卡片/按钮/文字一律不加投影；不做装饰性渐变 |
| 同上 → `design-md/linear.app/DESIGN.md`（次要） | 间距/圆角只取有限阶梯，不许临时造档 |

一句话：像 Apple 官网的产品页 —— 大留白、字大而稳、全站只有一处蓝，其余全靠留白和 hairline 分层。

> apple.md 里**没有动效规范**。下面的 `AppMotion` 三档时长是按 Apple 的手感定的，不是抄来的，
> 所以只在这份文档里生效。

## 四条硬规则

1. 一张屏只有一个强调色 `AppColors.Primary`。其余层次靠 hairline 边框 + 留白，不靠颜色。
2. `PageBg` 打底，`CardBg` 是纸面 / 面板的底。**页面级分层只用一条 hairline，不叠卡片、不叠边框。**
3. **渐变默认禁止，阴影默认禁止**，两条例外都必须是"这一层真的浮起来了"或"这一处真的在传递信息"：
   - 阴影：只允许给底部操作条 / 弹层 / Snackbar。apple.md 的原话是阴影"never to cards, never to buttons, never to text"。
   - 渐变：全站只有登录页品牌区那一条淡蓝洗色（`HeroWash` → `PageBg`），作用是让入口页和后面的表单分开。要再加一处，先改这份文档。
4. 间距、圆角、字号只能取 `AppSpacing` / `AppRadius` / `AppType`（图标尺寸除外）。要新增一档，先加到 token 里。

## 字号 AppType

页面里不许再写裸的 `fontSize`（同一个「章节标题」在不同页面会不一样大）。报头三行是这套阶梯的骨架：

| token | 值 | 用在哪 |
| --- | --- | --- |
| `AppType.eyebrow` | 11sp / +0.12em / InkFaint | 栏目 · 类别（报头最上面那行） |
| `AppType.title` | 30sp / 1.28 / 700 / -0.01em | 报头标题（一屏只出现一次） |
| `AppType.section` | 17sp / 600 | 章节标题 |
| `AppType.ledger` | 12sp / tabular-nums | 台账行左侧时间列 |
| `AppType.numeral` | tabular-nums | 任何"要上下对齐的数字"：字数、段号、计数 |
| `AppType.documentSizes` | 15 / 17 / 19 / 21sp，默认第 2 档 | **只作用连续正文**；字号调节只改正文，不动界面其它文字 |

## 交互四态

所有可点组件照抄这一套，值全在 `AppMotion` 里：

| 状态 | 表现 | token |
| --- | --- | --- |
| default | 常态 | — |
| focus | 2dp 外框，向外偏移 2dp | `focusWidth 2` / `focusOffset 2` |
| pressed | 缩到 0.97 或颜色加深 | `pressScale 0.97f` |
| disabled | `alpha 0.55` **且必须配一句"为什么点不动"** | `disabledAlpha 0.55f` |

## 唯一的例外：正文标注

正文里被批注锚定的字句允许带颜色，但**只以 1px 下划线 + 文字色出现，不铺底**：
冲突 / 已确认 `Danger` · 待核实 `Warn` · 有证据支持 `Success`。
颜色在这里是"这条属于哪一类"的图例，不是装饰，所以是全站唯一允许一屏出现多色的地方。
除此之外，任何页面都不许再引入第二种强调色；状态、级别、链路一律用**文字色**表达。

判断标准就一句：**颜色要么在说"这里有个状态"，要么在说"这个词属于哪一类"。说不出信息含义的颜色，一律删掉。**

## 间距 AppSpacing

`xxs 2 · xs 4 · sm 8 · md 12 · lg 16 · xl 20 · xxl 24 · huge 32`（单位 dp）

常用映射：列表项内边距 `md`；卡片内边距 `lg`；区块之间 `md`；页面左右安全边 `lg`；页面底部 `xxl`。

## 圆角 AppRadius

`bar 3 · chip 8 · inner 14 · card 18 · sheet 26`

`bar` 只给 eyebrow 竖条；`chip` 给图标方块和小标签；`inner` 给卡片里的次级卡片/列表项；`card` 给主卡片；`sheet` 留给底部弹层。

## 动效 AppMotion

全站动效一律走 `ui/theme/Motion.kt` 的 `AppMotion`，页面里不许写裸的毫秒数。

| token | 值 | 用在哪 |
| --- | --- | --- |
| `instant` | 120ms | 按下反馈、退场（离场一律比进场快） |
| `fast` | 200ms | 颜色变化、淡入淡出、标签切换 |
| `medium` | 320ms | 页面进出、卡片进场、整块内容位移 |
| `slow` | 420ms | 进度条连线这种"走完一段"的过程动画 |
| `flash` | 600ms | 动作提交后的中央轻反馈（送审成功 / 开始核验）停留时长 |

跟时长配套的四个 token：

`stagger 45ms`（同组元素逐个进场的间隔）· `pressScale 0.97f`（按下缩到 0.97）· `slideFraction 4`（页面横移只走屏宽的 1/4）·
缓动三档 `emphasized`（位移用）/ `decelerate`（过程动画用）/ `standard`（默认）。

三条动效纪律：

1. **方向要有意义**：进入详情往左推，返回往右推；平级切换（登录 ↔ 首页）只淡入不位移。
2. **别让用户等动画**：`instant` 给反馈、`medium` 给结构。超过 420ms 的一律砍短。
3. **一次只动一件事**：同一时刻不要既推页面又翻卡片。

## 颜色语义

| token | 值 | 用途 |
| --- | --- | --- |
| Ink / InkSoft / InkFaint | `#1D1D1F` / `#7A7A7A` / `#8E8E93` | 正文 / 次要说明 / 时间戳等最弱信息 |
| Primary / PrimaryContainer | `#0066CC` / `#E8F1FC` | 唯一强调色（Apple Action Blue）；选中态、图标、主按钮 |
| Line / PageBg / CardBg | `#E0E0E0` / `#F5F5F7` / `#FFFFFF` | hairline / 页面底（parchment）/ 卡片底 |
| SurfaceSunken / NoteBg | `#EFEFF2` / `#F7F7F9` | 下沉块底 / 批注与意见的底 |
| HeroWash | `#EAF2FC` | 登录页品牌区渐变起点，**全站唯一授权渐变** |
| Success / Warn / Danger | 绿 / 琥珀 / 砖红 | 已通过 / 需人工确认 / 退回与错误。**只做文字色 + 下划线/方点，不做填充** |
| Accent / AccentSoft | `#2F6E8F` / `#E7F0F5` | 第五类信息（匿名化提示） |
| MarkRed | `#D9534F` | 正文里命中的词高亮 |
| PrimaryDeep | `#00448A` | 需要比 Primary 更沉的一小块深色（如主按钮按下态） |

## 组件

- `ScreenTopBar(title, subtitle, onBack, actions)`：每屏顶部唯一标题，`subtitle` 放当前身份或计数。
- `Masthead(eyebrow, title, meta, trailing)`：报头。**页面级标题一律走它**，不要再用深色横幅或大卡片包标题。
- `SectionCard(title, ...)`：一条 hairline + 章节标题，**没有卡片底**。`EyebrowTitle` 保留给正文页内的短标题。
- `Hairline()` / 竖线：全站唯一的分层手法。
- `StatusWord(status)` / `SemanticWord(text, color)`：状态是纯文字 + 语义色。`StatusChip` 只是 `StatusWord` 的兼容别名。
- `Tag(text, bg, fg)`：文字 + 同色细框，不再填色块。
- `ChainBand(members)` + `chainProgressText(status, members)`：审核链带（6dp 方点 + 级次 + 姓名 + 状态词）。链长动态，**不要写死三级**。
- `LedgerRow(entry, isLast)`：台账行（左 52dp tabular 时间列 + 1px 竖轴 + 动作词）。流转记录一律用它，`TimelineRow` 是别名。
- `SegmentedRow`：分段切换。**嵌进卡片时必须传 `contentPadding = PaddingValues(0.dp)`**，否则双重缩进。
- `InfoBanner` / `EmptyHint`：解释性提示 / 空态。空态必须写清"下一步做什么"。
- 弹窗：`SubmitDocumentDialog`（选草稿或导入 Word）、`WordUploadDialog`、`NoteInputDialog`、`AnchoredNoteDialog`。
- `FindingCard(..., adopted, onCopy, onUndo)`：AI 建议的处置三件套 = 复制 / 一键采用 / 撤销采用，三种都要进流转留痕。
- `FilterChips(options, selected, onSelect)`：横向滚动筛选 pill，选中态主色实心 + 白字，最小高度 44dp。页内筛选一律用它，不要另做 Tabs。
- `DocumentPaper(title, onTitleChange, body, onBodyChange, charCount, paragraphCount, markCount)`：文稿纸（居中标题 + 连续正文 + 页脚计数）。**编辑稿件的正文一律走它，不要拆成"一段一个输入框"**。
- `WordRow`（词表页内部）：一行一个词条「原词 → 建议」，说明只在不是通用句时出现（`WordLists.GENERIC_NOTE`）。

## 交互规则

1. 卡片按压反馈交给 `Surface(onClick = ...)`，不再 `clip()` + `clickable()` 叠用（否则水波纹被裁掉、圆角对不上）。
2. `busy` 时禁用所有可点项，并 `alpha(0.55f)`；不要把 `if (busy) return` 藏在回调里，用户看不出为什么点不动。
3. 参数没填完就点击，要 `notify("...")` 说明缺什么，而不是默默无响应。
4. 一屏只有 1 个主按钮；退回类危险动作，按钮文案直接写"退回"。
5. 首页不按角色换版式，只有第四张卡片的文案与计数随身份变化。
6. 提示文案不要承诺当前身份做不到的事（例：写稿人身份下不该出现"这张表可增删改"）。
7. 动效一律走 `AppMotion`：按下缩 `pressScale`，列表/卡片进场用 `stagger` 错峰，页面切换用导航层统一写法，页面里不写裸毫秒数。
8. 颜色只在表达状态或分类时才出现；纯装饰的色块、投影、渐变一律不加（见「四条硬规则」第 3 条）。

## 文案规则（匿名红线）

- 不出现真人姓名。身份统一写：写稿人 / 一审 · 编辑 / 二审 · 指导老师 / 终审 · 负责人 / 发布人员 / 管理员。
- 不出现校名、院系名、实验室名。演示数据统一用"本校""校内公众号""教学科研场所"。
- AI 只提示不判定：界面文案用"待核实""建议确认"，不用"错误""判定"。
