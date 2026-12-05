# UI / 动效调研结论（2026-12-05）

> 用途：给"反重力重构"定视觉与动效口径。**下面每个数字都是从官方文档原文抄的**，不是感觉。
> 原始正文：`research/design-refs/raw/`；页面截图：`research/design-refs/shots/`。

## 0. 先给三句结论

1. **"国外设计站打不开"是误判。** 本机跑着 Clash 代理 `127.0.0.1:7897`，只是没设环境变量。Google 系站点（m3.material.io、developer.android.com）直连超时、走代理 200。本轮全部走代理抓回，含 M3 官方 token 表原文。
2. **Google 现在主推的视觉是 M3 Expressive**：高饱和分区色块 + 超大圆角 + **弹簧动效（spring，不是固定时长曲线）**。这正是"别再像早期小程序"的现成答案，而且 Compose 原生支持（官方说 21 个组件已默认用它）。
3. **落地方向**：换一套 token（色 / 圆角 / 字 / 动效）+ 底部导航三入口 + 全站弹簧动效 + 关键动作中央反馈。旧 `android/DESIGN.md` 的"白卡 + hairline + 单一蓝"整体弃用（已在该文件加弃用标记）。

## 1. 复现命令（下次自己也能抓）

```powershell
$proxy='http://127.0.0.1:7897'
agent-browser --session d --proxy $proxy --ignore-https-errors open "<url>"
agent-browser --session d read          # 必须无参，读的是刚打开的活页面
agent-browser --session d screenshot "out.png"
```

三个坑：
- `agent-browser read <url>` 是当场去 fetch，**不带 --proxy 会超时**；要先 `open`（走代理）再 `read`。
- `--ignore-https-errors` 必须加：本机证书吊销列表离线，curl 会报 `CRYPT_E_REVOCATION_OFFLINE`。
- 给 `open` / `read` 加 `--full-page` 会直接失败；截图单独发 `screenshot`。

## 2. 抓到了什么（来源 → 文件）

| 来源 | 文件 | 拿到了什么 |
| --- | --- | --- |
| m3.material.io/styles/motion/overview | `raw/m3-motion-overview.txt` | 弹簧三属性、两种 motion scheme、spring token 命名法 |
| m3.material.io/styles/motion/easing-and-duration/tokens-specs | `raw/m3-motion-tokenspecs.txt` | **缓动 token 的 PathInterpolator 原值 + 时长 token 原值** |
| m3.material.io/styles/shape/overview | `raw/m3-shape.txt` | 圆角新档 20/32/48/full、35 个形状、shape morph、"圆方对比做张力" |
| m3.material.io/components/navigation-bar/overview | `raw/m3-navbar.txt` | 底部导航 3–5 项、无阴影、pill 指示器、flexible 变体更矮 |
| m3.material.io/components/bottom-sheets/overview | `raw/m3-bottomsheets.txt` | 顶部圆角 **28dp**、最大宽 640dp、拖拽手柄 48dp |
| m3.material.io/styles/color/overview | `raw/m3-color.txt` | 26+ color roles、动态取色、对比度自动配对 |
| m3.material.io/styles/typography/overview | `raw/m3-typography.txt` | type scale + editorial treatments |
| developer.android.com …/animation/quick-guide\|customize\|movement\|introduction | `raw/compose-animation-*.txt` | Compose 全部动效 API 与 `spring()` / `tween()` 参数 |
| developer.android.com …/components/bottom-sheets\|navigation-bar | `raw/compose-*-comp.txt` | Compose 组件落地写法 |
| developer.android.com …/designsystems/material3 | `raw/compose-material3-ds.txt` | Compose M3 主题/动态色用法 |
| developer.apple.com HIG motion / sheets / tab bars | `raw/hig-*.txt` | 佐证：iPhone 顶部层级用底部 tab bar；sheet 是标准"就地展开"容器 |
| lawsofux.com | `raw/lawsofux.txt` | UX 原则（可用来说服评委"我们有原则依据"） |

截图（8 张，M3 现站本身就很"酷炫"，可直接当风格参考）：
`shots/m3-motion.png`、`m3-navbar.png`、`m3-bottomsheet.png`、`m3-color.png`、`m3-typography.png`、`m3-shape.png`、`compose-animation.png`、`compose-navbar.png`

## 3. 动效规范（直接抄，别自己编）

### 3.1 M3 缓动 token（Android 原文参数）

| Token | Android 写法 |
| --- | --- |
| `md.sys.motion.easing.emphasized` | 复合曲线（M3 的招牌缓动，配长时长用） |
| `md.sys.motion.easing.emphasized.decelerate` | `PathInterpolator(0.05f, 0.7f, 0.1f, 1f)` |
| `md.sys.motion.easing.emphasized.accelerate` | `PathInterpolator(0.3f, 0f, 0.8f, 0.15f)` |
| `md.sys.motion.easing.standard` | `PathInterpolator(0.2f, 0f, 0f, 1f)` |
| `md.sys.motion.easing.standard.decelerate` | `PathInterpolator(0f, 0f, 0f, 1f)` |
| `md.sys.motion.easing.standard.accelerate` | `PathInterpolator(0.3f, 0f, 1f, 1f)` |

### 3.2 M3 时长 token（原文毫秒）

- short：50 / 100 / 150 / 200 —— 小组件、开关、按压
- medium1：250 / 300 / 350 / 400 —— 跨中等区域的转场（FAB 展开成 sheet = 400 + emphasized）
- long：450 / 500 / 550 / 600 —— 大面积、强调型转场（卡片展开全屏 = 500 + emphasized）
- extra-long：700 / 800 / 900 / 1000 —— 环境型、无用户输入的动效（轮播 = 1000）

### 3.3 M3 Expressive 的弹簧（官方口径）

- **两种 motion scheme**：`expressive`（结尾会过头再弹回来，适合"高光时刻"）/ `standard`（几乎不回弹，功能型产品用）。全站应统一用一种。
- **一根弹簧三个参数**：`stiffness`（越硬越快到位）、`damping`（越大越快停，**=1 完全无回弹**）、`initial velocity`（初速度，影响总时长）。
- **token 命名**：`md.sys.motion.spring.{fast|default|slow}.{spatial|effects}`
  - `spatial` 管**会动的**：位移、旋转、尺寸、圆角 —— 允许回弹；
  - `effects` 管**不该回弹的**：颜色、透明度。
  - 速度三档：小元素用 fast，默认用 default，大元素用 slow。
- Compose 侧用 `MotionScheme` 对象统一切换，组件级不用逐个改。
- 官方说明：缓动+时长那套**已不再维护**，新项目应迁到弹簧；缓动那套只留给"还没升级的转场"。

### 3.4 Compose 落地建议（本轮就用这几条）

```kotlin
// 默认弹簧：顺滑、几乎不回弹（功能型交互）
val AppSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy,
                              stiffness = Spring.StiffnessMedium)

// 高光时刻：轻微回弹
val HeroSpring = spring<Float>(dampingRatio = Spring.DampingRatioLowBouncy,
                               stiffness = Spring.StiffnessMediumLow)

// 纯颜色/透明度变化（不许回弹）
val EffectTween = tween<Float>(durationMillis = 200, easing = LinearEasing)

// 页面转场
AnimatedContent(transitionSpec = {
    (slideInHorizontally { it / 6 } + fadeIn(tween(180)))
        .togetherWith(slideOutHorizontally { -it / 8 } + fadeOut(tween(120)))
})
```

### 3.5 什么时候用哪个

| 场景 | 用 | 数值 |
| --- | --- | --- |
| 按钮/开关按压 | spring | 150–200ms 等效，damping 1.0 |
| 列表项进场 | spring 或 tween | 250ms standard decelerate |
| BottomSheet 弹出 | 组件默认 + 顶部圆角 28dp | — |
| 状态/颜色变化 | effects tween | 200ms |
| 送审成功、签发成功（中央动效） | emphasized tween 或 HeroSpring | 500–1000ms |
| AI 核验进行中 | 循环 shape morph | 1200ms/圈，LinearEasing |

## 4. 颜色 / 字体 / 形状 / 组件（抄过来的硬约束）

- **颜色**：M3 有 26+ 语义色角色（primary / container / surface / on-* …），配对已保证对比度；主色从旧设计的"单一蓝"放开为**一组分区色**。导航栏选中态文字色从 `on-surface-variant` 改成 `secondary`。
- **形状**：圆角 token 新档 = large **20dp**、extra-large **32dp**、extra-extra-large **48dp**；"全圆"用 `full`（不再是尺寸的 50%）。官方鼓励**圆 + 方混用制造张力**（比全圆更有记忆点），但"没有含义的形状一律别加"。
- **BottomSheet**：顶部圆角 28dp、最大宽 640dp、手柄触控区 48dp。官方定位：**次要内容就地展开**，不离开当前页面 —— 正好就是我们要的"原地查看材料依据"和"就地批注"。
- **底部导航**：3–5 个目的地、等权、跨页不变；手机宽度 <600dp 用；**无阴影**，选中项用 pill 形指示器；M3 Expressive 新增更矮的 flexible 变体。
- **字体**：M3 type scale + "editorial treatments"（长文允许更大的标题与更强的字号对比）；中文长文正文维持 17sp/行高 30 左右的阅读舒适区。

## 5. 视觉方向三选一（推荐 B）

| 方案 | 长什么样 | 评价 |
| --- | --- | --- |
| A 克制专业（Linear/Apple 风） | 近单色、hairline 分层、大字留白 | 稳，但"酷炫"不足，且旧设计已经在这个方向 |
| **B M3 Expressive 实用版（推荐）** | 分区色块（稿件状态/角色各一色）+ 大圆角 20/28 + 全站弹簧 + 中央反馈 | 一眼看出"新"，且不牺牲长文阅读；工程量可控 |
| C 强动效展示版 | 全屏共享元素转场 + 骨架屏 + 2.5D 分层 | 演示炸场，但本轮时间不够 |

**建议：B 打底；只把 3 个"高光时刻"（送审、AI 核验、签发通过）用 C 的手法做足。**

## 6. AppTokens v2 草案（写进 Compose，替换旧 AppColors/AppSpacing/AppRadius/AppMotion）

**色（亮色）**

| 角色 | 值 | 用在哪 |
| --- | --- | --- |
| Primary | `#0B57D0` | 主按钮、当前页签 |
| OnPrimary | `#FFFFFF` | 主按钮文字 |
| PrimaryContainer | `#D3E3FD` | 选中 pill、轻提示底 |
| Highlight | `#FF5C39` | AI 高光、hero 时刻 |
| Success / Container | `#12805C` / `#C6EFDF` | 通过、已处理 |
| Danger / Container | `#B3261E` / `#F9DEDC` | 退回、敏感词 |
| Warning / Container | `#8A5300` / `#FFE9BE` | 待核实 |
| Surface | `#FFFFFF` | 卡片、正文纸面 |
| SurfaceContainer | `#F4F5F8` | 分组底、输入框底 |
| Background | `#EFF1F5` | 页面底 |
| Ink | `#14202B` | 正文 |
| InkSecondary | `#5A6672` | 辅助文字 |
| Hairline | `#DFE3E8` | 分隔线（只在需要时） |

**圆角**：`xs 8 · sm 12 · md 16 · lg 20 · xl 28 · full 999`
**间距**：`4 / 8 / 12 / 16 / 20 / 24 / 32 / 40`
**字阶**：`display 32/40 · headline 24/32 · title 18/26 · body 16/26 · bodyLong 17/30 · label 13/18`
**动效**：见第 3 节表格（默认 `AppSpring`，高光 `HeroSpring`，颜色 `EffectTween`）
