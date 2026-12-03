# research · 新闻审批调研与证据工作区

> 本目录是**独立调研工作区**，不修改 App 源码；所有资料、知识库与报告集中在此。
> 主题：高校新闻审批制度调研 + APK 目标受众真实数据 + 证据缺口清单（用于"关于本 App 的新闻稿"送审）。
> 采集 / 整理时间：2026-12-03。

## 一、目录结构

```
research/
├── README.md                     # 本文件
├── source_index.xlsx             # 全部资料的机读索引（表头 + 36 条）
├── approval_requirements/
│   ├── csu/                      # 中南大学制度 + 审批表原件
│   └── other_universities/       # 其他高校制度（仅横比）
├── news_articles/                # 真实新闻稿件网页 + 正文提取
├── statistical_reports/          # 统计数据 / 公报网页 + 正文提取
├── policies/                     # （预留）
├── original_sources/             # 原始文件归档（含校级 OA「三审」制通知原件 PDF + 提取文本）
├── knowledge_base/
│   ├── verified_facts.md         # 只放有来源、可追溯的事实
│   ├── audience_analysis.md      # 受众规模与口径
│   ├── approval_rules.md         # 制度规则库（分级）
│   └── evidence_mapping.md       # 稿件表述 ↔ 证据 逐条映射
├── reports/
│   ├── 01_高校新闻审批制度调研报告.md
│   ├── 02_中南大学新闻审批要求核查报告.md
│   ├── 03_APK目标受众及真实数据分析.md
│   ├── 04_新闻稿件与报表资料索引.md
│   ├── 05_新闻审批材料准备清单.md
│   └── 06_待核实事项及证据缺口清单.md
└── _tools/
    └── build_source_index.py     # 生成 source_index.xlsx
```

## 二、证据分级（全局统一）

| 标记 | 含义 |
|---|---|
| 🟢 | 中南大学明文（官网 / 公开文件 / 校内 OA 通知） |
| 🔵 | 其他高校公开制度（**仅作行业横比，不可当本校制度**） |
| 🟡 | 由多个公开案例**归纳**出的常见做法 / 合理推断 |
| ⚪ | 目前**无法确认**，不得引用 |

## 三、重新生成索引

```powershell
$env:PYTHONIOENCODING='utf-8'
python "research\_tools\build_source_index.py"
```

## 四、核心结论速览

1. 高校新闻审核的**第一位要求是"内容真实、准确"**，并明确要核对**数据 / 人名 / 地名**、**引用须注明出处**（中南明文）。
2. **"要求提交受众 / 传播统计报表"找不到明文依据**——属推断，材料中不得写成规定。
3. 可核验的真实受众数据：学校在校生 **65280**、教职工 **5933**（官方）；全国高教规模 4846 万（教育部，背景）。
4. **App 自身的使用 / 效果数据目前一律为 0**，取得真实试点前不得写入任何数字。

## 五、工具能力实测（2026-12-03，逐项实跑验证）

| 能力 | 状态 | 实测说明 |
|---|---|---|
| 内置浏览器（iab）/ CUA 桌面控制 | ❌ 不可用 | 报 `codex app-server exited before returning response`；`Browser undefined does not support creating tabs` |
| 浏览器自动化 `agent-browser` CLI | ✅ 可用 | `agent-browser 0.45.0`（`C:\Program Files\nodejs\agent-browser.ps1`）；`open / read / snapshot -i -u / click` 均实测成功 |
| 联网检索（open-websearch MCP） | ✅ 可用 | 制度 / 稿件检索的实际检索通道 |
| HTTP 抓取（curl / Invoke-WebRequest） | ✅ 可用 | 访问 `news.csu.edu.cn` 需伪装 Googlebot UA |
| 本地文件读写 + 解析 | ✅ 可用 | pypdf 7.2.0 / python-docx 1.2.0 / openpyxl 3.1.5 已装，用于解析归档原始 PDF / DOCX / XLSX |
| 屏幕 OCR | ✅ 可用 | rapidocr_onnxruntime + OpenCV 5.1.0 + NumPy 2.5.5 + Pillow 13.0.0 |
| 读取微信窗口内容 | ⚠️ 部分可用 | `ctypes` 调 `PrintWindow(hwnd, hdc, 2)` 后 OCR：**可读出群名、未读数、聊天预览与滚动历史**；但该窗口是 Qt + D3D 合成，PrintWindow 会留**大面积黑块**，**不足以精确定位并点击按钮** |
| 微信窗口点击 / 前台化 | ❌ 不可用 | 全屏 bilibili 窗口（HWND 919326，z 序更高）压住微信；`SwitchToThisWindow` 会被抢回焦点，`SetWindowPos(HWND_TOPMOST)` 对全屏窗口无效。仅 `PostMessage WM_MOUSEWHEEL` 滚动实测有效 |

> 结论：**资料调研、下载、解析、报告全部由 Agent 完成**；微信侧只做**只读核对**——群名已确认为「本校新闻审批群」（6 人、55 条未读），群公告无法读取（原因见上表）。**发送动作必须由用户确认后才执行**。

## 六、纪律

- **禁止编造**新闻、数据、来源；严格区分已证实 / 推断 / 未知。
- 不修改 App 源码；本目录为独立工作区。
- 对外材料中的校名、人名按匿名要求处理（内部记录保留真实名称以便追溯）。
