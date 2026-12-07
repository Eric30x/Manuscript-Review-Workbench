# Mobbin 设计参考研究（Manuscript Review Workbench）

日期：2026-12-06 ｜ 阶段：设计研究（只读，未改动任何业务代码）
方法：Codex 侧边浏览器（ChatGPT in-app browser）实际访问 Mobbin，逐个打开界面页并目视确认

---

## 0. 平台实况（免费档实测，先说清楚边界）

| 能力 | 实测结果 |
|---|---|
| Mobbin MCP 连接器 | 三个工具全部返回 `Mobbin MCP requires a paid plan. Upgrade at https://mobbin.com/pricing...` → **不可用** |
| 搜索结果页 `/search/apps/ios?content_type=screens&q=…` | 显示 `Showing 938 screens`，但**只渲染 3 张卡**，其余被 `Access all 720,061 screens` 付费墙挡住 |
| 单张界面页 `/screens/{uuid}` | ✅ **完全开放**：全分辨率真图 + 约 20 张「相似界面」链接（免费档唯一的发现机制） |
| 流程名列表 `/apps/{slug}/{uuid}/flows` | ✅ 名称与数量可见（如 Docusign 显示 `Showing 65 flows`） |
| 流程详情 `/flows/{uuid}` | ❌ 模糊 + 付费墙 |
| App 详情页 `/apps/{slug}` | ❌ `PRO — Upgrade for full access` |
| **Copy to Figma** 按钮 | ❌ 免费档**不存在**此按钮 |
| **Copy** 按钮 | ✅ 会把**全分辨率位图**放进系统剪贴板（实测取到 1179×2676 的 Slack 界面），可直接粘贴进 Figma |

**关于「Copy 能不能直接丢进 Figma」**：能，但只能得到**扁平位图**。官方插件页
（`figma.com/community/plugin/1332649462188834894/mobbin-copy-to-figma`）自述：
「This plugin **does not convert screenshots into editable Figma designs**. It is a convenience tool for
**bulk-exporting screenshots** from Mobbin to Figma.」——即官方插件也只是批量导出截图，不会变成可编辑图层。

**付费页一律跳过，未做任何付费操作。**

---

## 1. 一个必须先告知的结论：Mobbin 里没有真正同类产品

在 Mobbin 中**不存在**「稿件送审 → 逐级签发」这一形态的 app。因此本研究采用**三条替代路径**取证：

1. **文档签署/审批流** → Docusign。其流程清单与我们的审核链几乎一一对应
   （`Requesting a signature` / `Adding recipients` / `Reordering signing order` /
   `Saving an envelope as a draft` / `Editing a document` / `Deleting a document`）。
   ⚠️ **但流程详情页在免费档被锁，我没有看到它的界面，因此下列参考清单中不包含 Docusign**——
   把它写成「已研究的参考页面」会是编造。
2. **待办 / 收件箱**（待我处理、计数、分组、批量动作）→ monday.com、Slack、ClickUp、Todoist、Tiimo
3. **文档正文 + AI**（正文、AI 结论锚点、追问）→ Notion、Craft、GitHub Copilot
4. **内容审核**（规则化判定 + 动作）→ Reddit 版务规则

---

## 2. 九个参考页面（均已打开具体页面并目视确认）

> 每条的「来源」为该界面在 Mobbin 上的真实 URL，均已核验产品归属。

### 01 Slack —「Later」/ In Progress
来源：https://mobbin.com/screens/4d2260ac-1fa0-4893-8aba-f51834f5d32f

- **布局与层级**：顶部返回 + 大标题 `Later` + 加号 / 筛选；下方**三等分分段筛选**
  `In Progress 2` / `Archived` / `Completed`（选中项带下划线指示条，计数跟在标签后）；
  列表为卡片，每卡自上而下 = 来源频道（`#product-updates`）+ 相对时间（`6m ago`）→
  头像 + 姓名 + 内容摘要 → 动作行（实心绿色 `Complete` + 描边图标按钮「稍后提醒」）；
  底部 Slack 主导航 + 搜索 FAB。
- **导航方式**：底部 tab（我们已排除）+ 顶部分段筛选。
- **风格**：白底、单色主行动；品牌紫只出现在导航选中态；元数据右对齐成一行。
- **值得迁移**：① **卡片内只放一个实心主行动**，其余降为图标/描边；
  ② 元数据（来源 + 相对时间）压成**一行右对齐**，不占第二行；
  ③ 分段筛选带计数。
- **不适合**：品牌色 + 头像圈不适合「印刷感」方向；底部主导航与《前端重构文档》§1.3 冲突。

### 02 monday.com —「My work」
来源：https://mobbin.com/screens/669c934e-c45f-4d9f-a558-b4a72f04c6ea

- **布局与层级**：顶部 `My work` + 视图切换；一行过滤胶囊 `Hide done items` / `Boards (2)` / `Following (2)`；
  **大数字计数块横排** `2 This Week` / `1 Next Week` / `0 Later`（选中态 = 淡色底 + 描边）；
  分组卡片 `Draft` / `Leads`，每张卡**左侧一条彩色竖条**做归属强调；右下蓝色圆形 FAB。
- **值得迁移**：① **工作台首页的计数范式**——数字大、标签小，一眼看清「待我处理多少」；
  ② 分组强调用**左侧竖条**而不是整卡填色。
- **不适合**：同时使用紫 + 蓝两个强调色，违反「一屏一个强调色」；FAB 与底部操作条语义重复。

### 03 Notion — AI 文档摘要
来源：https://mobbin.com/screens/1c807ff3-120e-47ad-9e6b-66f2c6386e17

- **布局与层级**：返回 + 标题 `Meeting @Last Sunday` + `Private` 副标题 + 分享 / 更多；
  正文为**项目符号列表，每条结论带可点击的上标引用编号**（①②③），其中一条被选中高亮；
  卡片底部 `Auto ⌄`（模式切换）+ 👍👎 反馈；页面底部 `Ask AI` 输入条与 FAB。
- **值得迁移**：⭐ **本项目最需要的一条**——AI 结论与原文/材料之间用**上标编号建立双向锚点**，
  正文本身保持干净，不靠色块标注。
- **不适合**：👍👎 反馈粒度太粗；我们的检查项需要「复制 / 一键采用 / 撤销」三档。

### 04 ClickUp — Inbox（深色）
来源：https://mobbin.com/screens/ddf8cb1b-0a68-4d0e-8cb4-eccab5f3969c

- **布局与层级**：搜索框；**四个标签页** `Important` / `Other 2` / `Snoozed` / `Cleared`
  （标签右侧带计数徽标）；一行过滤胶囊 `Assigned to me` / `Mentions` / `Unread`；
  按 `Today` 分组；行 = 标题 + **右对齐时间** + 计数徽标，
  **第二行专门解释「为什么出现在这里」**（`Task is overdue. Due date was Nov 8 9:05 PM`），
  另有优先级点与头像。
- **值得迁移**：① **二级筛选** = 第一级标签页（带计数）+ 第二级过滤胶囊；
  ② 行的第二行写**原因**——直接对应我们「当前处理人 / 当前状态 / 为何待办」；
  ③ 行内放入口而不是整页跳转。
- **不适合**：深色主题与纸面方向相反；每行都放头像会明显变吵。

### 05 Reddit — 版务规则「Rule 3 · Auto Enforce」
来源：https://mobbin.com/screens/b63bb58b-2a0f-4dbe-8c58-33d648727ecb

- **布局与层级**：`Setup` / `Insights` / `Test` 三标签；一张规则卡 =
  规则编号标题 + 说明 + **枚举子条件** + 判定动作开关（`Auto Enforce`）；
  下方 `NOTE` 文本 + `Remove for review` 动作 + **能力边界说明**
  （`Now, Auto-enforce isn't available for comments yet.`）。
- **值得迁移**：⭐ **「一条检查项 = 一张规则卡」四件套**：判定条件 / 影响范围 / 可执行动作 / 禁用原因。
  正好承载我们 8 类 AI 检查项。
- **不适合**：开关（switch）表达「启用-禁用」，而我们的检查项是「有结论的判定」，不是开关。

### 06 Tiimo — 每日复盘「Remaining tasks」
来源：https://mobbin.com/screens/37254920-9f48-4a03-bcca-23944e14ea7f

- **布局与层级**：顶部 `Thursday, April 15` + 关闭 + 一句说明
  （`These are the remaining tasks. Anything you want to move to another day?`）；
  任务行可勾选；**底部批量动作堆叠**：主按钮 `Move 8 to tomorrow (8)`、
  次按钮 `More options to move (8)`、文字按钮 `See all remaining tasks`。
- **值得迁移**：**批量动作收尾页的三级结构**（主 / 次 / 更多），且**动作上显示受影响数量**。
- **不适合**：三个按钮同时堆在底部与我们「一屏一个实心主按钮」有张力——
  我们保留数量提示，但只留一个实心。

### 07 GitHub Copilot —「Review plan」
来源：https://mobbin.com/screens/51173032-dbcb-4403-8546-777824753598

- **布局与层级**：返回 + 标题（计划名）+ 仓库副标题 + 更多；`View script.js` 一行；
  **一张带 eyebrow 标签与图标的面板**（`Review plan`）；面板内：
  大标题 `Dark Theme Implementation Plan` → 分节标题 `Overview` → 正文 →
  `1. Define CSS custom properties (variables)` → 项目符号 + **等宽字体**代码段；
  页面底部 `Follow up` 追问输入；底部主导航。
- **值得迁移**：⭐ **AI 检查报告的容器范式**：eyebrow（「AI 检查」）+ 图标 →
  分节标题 → 项目符号 → 引文/代码用等宽块 → 底部「追问」入口。
  与 Notion 的「上标编号」互补：一个给结构，一个给锚点。
- **不适合**：底部四 tab 导航不适用；配色跟随系统深浅不必照搬。

### 08 Craft — 文档审阅 / AI 改写
来源：https://mobbin.com/screens/9c2a94b4-62e9-410b-ad16-cb40c3a1d536

- **布局与层级**：文档标题；AI 改写面板 = 说明（`Cleaner and more concise:`）+
  **引文块（被引用的原句）** + `The key improvements...` 项目符号 + **一条勾选圆点**（采纳态）+
  一句追问（`Which direction resonates with your actual project goals?`）+
  `Ask for Feedback` 与 `Document Review` 两个芯片。
- **值得迁移**：**「引用原句 + 改进点 + 一键采纳」三件套**；次级入口用芯片表达。
- **不适合**：把 AI 建议做成整页面板会与「正文是主角」冲突——我们应做成侧栏 / 抽屉。

### 09 Todoist —「Today」
来源：https://mobbin.com/screens/7ff218cf-1ddd-47ee-9123-72535e5f9283

- **布局与层级**：`Today` 标题 + 计数 + 视图 / 更多 / 加号；分组 `Overdue 4`，
  **分组头右侧内联一个批量动作 `Reschedule`（红色文字，无框无底）**；
  任务行 = 复选框 + 标题 + 第二行元数据（红色日期芯片 `2 Dec 2025`、链接图标、`#project` 标签）；
  底部胶囊 tab bar。
- **值得迁移**：⭐ ① **分组头放组内批量动作**；② 元数据第二行用**芯片**；
  ③ 逾期用**语义色文字**而非色块填充。
- **不适合**：底部胶囊 tab bar 已排除；标签色块我们改为语义色文字。

---

## 3. 项目整体视觉方向：印刷品排版 + 一条 hairline 分层 + 一个强调色

九张参考共同指向三条（与仓库 `android/DESIGN.md` v2 口径一致，此处只是印证）：

1. **纸面是主角**。凡「高级」的都把钱花在正文/列表本身（Notion、Craft、GitHub Copilot）；
   靠卡片分层的那张（monday）恰恰是用**计数和竖条**分层，不靠阴影。
2. **状态用文字色 + 一个点或一条线**：Todoist 的逾期是红字、Slack 的完成是唯一实心按钮。
   填色块在九张里只出现在**选中态**。
3. **动作密度克制**：列表行最多两个动作，且只有一个实心。

---

## 4. 四个页面的初步设计建议

### 4.1 工作台首页
- **计数带（借 monday）**：`待我处理 3` / `我发起 2` / `已完成 5`。
  数字 28–32px、`tabular-nums`；标签 13px InkFaint。选中态 = 淡底 + 1px 描边，**不用彩色**。
- **下方直接进列表**，分组头右侧内联次要动作（借 Todoist 的 `Reschedule` 位置）。
- 首屏三问必须一眼可答：**这是什么稿件 / 谁在处理 / 我能做什么**。

### 4.2 稿件列表
- **二级筛选（借 ClickUp）**：第一级标签页 `待我处理 / 我发起的 / 全部`（带计数徽标）；
  第二级过滤胶囊 `进行中 / 已退回 / 已签发`。
- **行内第二行写「原因」**（借 ClickUp 的 `Task is overdue.`）：
  `等待你初审 · 已等待 2 天`，语义色文字，不用色块。
- 不用头像圈——姓名就是文字。

### 4.3 稿件详情
- **正文为主角**：居中纸面，中文行宽 34–40 字（借 Notion / Craft 的正文密度）。
- **AI 结论锚点（借 Notion）**：上标编号，点击跳到原句；跳转后原句左侧 2dp 强调竖线。
- **右栏（桌面）用一条竖 hairline 分隔，不做卡片**；页签 3 个：`流转 / 批注 / AI 检查`
  （借 Reddit 的三标签 + GitHub Copilot 的面板结构）。
- **AI 检查每条 = 规则卡（借 Reddit）**：判定 + 影响范围 + 三动作
  （复制 / 一键采用 / 撤销，借 Craft 的「引用原句 + 改进点 + 采纳」）。
- **底部操作条只有一个实心按钮** = 当前角色主行动（借 Slack 单实心）。

### 4.4 审核页面
- **AI 检查报告** = 面板 + 分节 + 引文块 + 底部追问（借 GitHub Copilot）；
  「重新核验」把新问题**追加**到旧列表，旧问题一字不改。
- **流转记录 = 左对齐台账行**：左侧固定 52px 时间列（12px `tabular-nums`、InkFaint）+
  1px 竖轴 + 动作词（15px）+ 执行人 + 语义色状态词；引文块缩进对齐。
  **没有彩点、没有头像圈**——九张参考里没有任何一个用彩点做时间轴。

---

## 5. Design System 建议

> 与 `android/DESIGN.md` v2 同口径；Mobbin 参考用于印证，不另立一套。

### 颜色
| 角色 | 值 | 依据 |
|---|---|---|
| 强调色 | `#0066cc`（全屏唯一） | 九张参考的「选中/主行动」只用一个色相；monday 双色是反例 |
| 纸面 / 页面底 | `#ffffff` / `#f5f5f7` | Slack / Notion / Craft 的正文都是纯白纸面 |
| 墨色三级 | Ink `#1d1d1f` / InkSoft `#4a4a4f` / InkFaint `#86868b` | 标题 / 正文 / 元数据同一墨色三级明度 |
| 分隔 | `#e0e0e0` 1px hairline | 参考全部靠 hairline 分层，不靠阴影 |
| 语义色 | Success `#0a7d33` / Warn `#9a6b00` / Danger `#c0392b` | 只做**文字色** + 1px 下划线或 4px 方点（Todoist 逾期红字） |

### 字体
- 报头 eyebrow：11px / `+0.12em` / InkFaint（借 GitHub Copilot 的 `Review plan` 标签）
- 标题：30px / 1.28 / 700 / `-0.01em`
- 章节：17px / 600
- 正文：17px / 1.8，中文行宽 34–40 字
- 元数据：13px InkFaint；**数字一律 `tabular-nums`**

### 间距
- 4 的倍数。正文段间 16 / 章节间 32 / 页边距桌面 40、窄屏 20
- 列表行高 ≥ 64，行内上下 12；分组头与首行间 8

### 圆角
- 纸面 0（参考中正文容器都是直角）/ 面板 14 / chip 8 / sheet 26
- **不要三套以上圆角并存**

### 按钮
- 主：实心强调色，高 44，圆角 8，**全屏唯一**
- 次：1px 描边 + 墨色文字，高 44
- 文字：语义色文字，无底无框（借 Todoist 的 `Reschedule`）
- 图标：36×36 命中区，仅用于「稍后 / 更多」（借 Slack）

### 输入框
- 高 44，1px `#e0e0e0` 描边；focus = 2dp 强调色外框、offset 2
- 追问 / 反馈输入条贴底（借 GitHub Copilot 的 `Follow up`）

### 状态标签
- 一律**文字 + 语义色**，可选 1px 下划线或 4px 方点；**不用填充色块**
- chip：圆角 8、高 24、左右 padding 8

---

## 6. 交付物与存档

- **参考原图**（9 张，webp / png）：
  `docs/redesign/2026-12-06/v2/evidence/mobbin/`
  （`slack-later.png` 为全分辨率 1179×2676；其余为 720×1681 webp）
- **Figma 分析板**：文件 `GsfisXq06eVbZBHjBA6a8k` → 板 `22:3`「Mobbin 参考 · 分析板」，
  含 9 张参考图 + 9 条标注（产品名 / 页面名 / 可迁移点），横向排布于 y=640 行。
- 全程**未改动任何业务代码**；`docs/` 为 git 忽略目录，**未对 git 仓库产生任何改动**。
- Mobbin 付费页面全部跳过，未做任何付费操作。

## 7. 进入 Figma 设计阶段前需要你确认

1. 视觉方向是否采用「印刷感 + 单强调色」（第 3 节）？
2. 稿件详情页采用 **A「报头·台账」** 还是 **B「批注本·双侧注记」**？
3. AI 检查的锚点方式：**上标编号（Notion）** / **引文块（Craft、GitHub Copilot）** / 两者并用？
4. 工作台首页是否需要 **monday 式计数带**？
