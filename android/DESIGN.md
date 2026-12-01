# 安卓端设计规范

这份文档是 `app/src/main/java/com/newsreview/workbench/ui/` 下所有界面的唯一口径。
改样式先改这里的 token，不要在页面里写裸的 `dp` 和色值。

## 参照来源（2026-12-01 定稿）

| 来源 | 拿了什么 |
| --- | --- |
| `VoltAgent/awesome-design-md` → `design-md/aljazeera/DESIGN.md` | 骨架：平白纸底、hairline 分隔、**一张屏只有一个强调色**、eyebrow lockup（竖条 + 小字标签） |
| 同仓库 → `design-md/linear.app/DESIGN.md` | 纪律：间距/圆角必须是有限阶梯、状态用 pill、**禁止多色与渐变**、禁止阴影 |

两者合起来的效果：内容像一份可审的公文，而不是一个装饰性 App。

## 三条硬规则

1. 一张屏只有一个强调色 `AppColors.Primary`。其余层次靠 hairline 边框 + 留白，不靠颜色。
2. `PageBg` 打底，内容装进 `CardBg` 白卡 + `1dp Line` 边框。层次靠边框，不靠阴影、不用 elevation。
3. 间距与圆角只能取 `AppSpacing` / `AppRadius`（图标尺寸除外）。要新增一档，先加到 token 里。

## 唯一的例外：正文词表标色

正文里被词表命中的词允许直接标色：错别字 `MarkRed` / 敏感词 `Warn` / 规范用语 `Accent` / 匿名化 `Primary`。
这是全站唯一允许一屏出现多色的地方，因为颜色在这里是"这条要怎么处理"的图例，不是装饰。
除此之外，任何页面都不许再引入第二种强调色。

## 间距 AppSpacing

`xxs 2 · xs 4 · sm 8 · md 12 · lg 16 · xl 20 · xxl 24 · huge 32`（单位 dp）

常用映射：列表项内边距 `md`；卡片内边距 `lg`；区块之间 `md`；页面左右安全边 `lg`；页面底部 `xxl`。

## 圆角 AppRadius

`bar 3 · chip 8 · inner 12 · card 16 · sheet 22`

`bar` 只给 eyebrow 竖条；`chip` 给图标方块和小标签；`inner` 给卡片里的次级卡片/列表项；`card` 给主卡片；`sheet` 留给底部弹层。

## 颜色语义

| token | 值 | 用途 |
| --- | --- | --- |
| Ink / InkSoft / InkFaint | `#1B1D21` / `#6B7280` / `#98A1AD` | 正文 / 次要说明 / 时间戳等最弱信息 |
| Primary / PrimaryContainer | `#1F3A5F` / `#DCE7F5` | 唯一强调色；选中态、图标、主按钮 |
| Line / PageBg / CardBg | `#E3E7EE` / `#F6F7F9` / `#FFFFFF` | hairline / 页面底 / 卡片底 |
| Success / Warn / Danger (+ \*Bg) | 绿 / 琥珀 / 砖红 | 已通过 / 需人工确认 / 退回与错误 |
| Accent / AccentSoft | `#2F6E8F` / `#E7F0F5` | 第五类信息（匿名化提示） |
| MarkRed | `#D9534F` | 正文里命中的词高亮 |
| NoteBg | `#F2F6FA` | 批注/意见的底 |

## 组件

- `ScreenTopBar(title, subtitle, onBack, actions)`：每屏顶部唯一标题，`subtitle` 放当前身份或计数。
- `SectionCard(title, ...)` + `EyebrowTitle`：主色 `bar` 竖条 + `titleSmall` 标题，全站卡片标题统一走它。
- `Tag(text, bg, fg)` / `StatusChip(status)`：pill 形态状态，不要改成长条按钮。
- `SegmentedRow`：分段切换。**嵌进卡片时必须传 `contentPadding = PaddingValues(0.dp)`**，否则双重缩进。
- `InfoBanner` / `EmptyHint`：解释性提示 / 空态。空态必须写清"下一步做什么"。
- 弹窗：`SubmitDocumentDialog`（选草稿或导入 Word）、`WordUploadDialog`、`ChannelPickerDialog`、`NoteInputDialog`、`AnchoredNoteDialog`。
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

## 文案规则（匿名红线）

- 不出现真人姓名。身份统一写：写稿人 / 一审 · 编辑 / 二审 · 指导老师 / 终审 · 负责人 / 发布人员 / 管理员。
- 不出现校名、院系名、实验室名。演示数据统一用"本校""校内公众号""教学科研场所"。
- AI 只提示不判定：界面文案用"待核实""建议确认"，不用"错误""判定"。
