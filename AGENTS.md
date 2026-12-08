# 项目说明（给 AI 编码助手）

## 技术栈（不要更换）

- Android 客户端：Kotlin + Jetpack Compose，minSdk 26
- 后端：FastAPI（Python），AI 核验走 DeepSeek
- 目录：`android/`（App）、`backend/`（服务）、`docs/`、`research/`

## 硬性约束

- 不要更换技术栈，不要引入跨平台框架（Flutter / React Native 等）。
- 改造期间后端接口保持向后兼容，新增字段一律可选。
- 绝不提交密钥；`backend/.env` 已被 gitignore，任何输出里密钥一律掩码。

## 口径（谁说了算）

- **功能需求**：《前端重构文档》（V1.0，2026-12-05，280 段 + 28 表）。冲突时一律以它为准。
- **视觉规范**：`android/DESIGN.md`（v2，唯一口径）+ `ui/theme/Theme.kt` 的 token。不要在页面里写裸的 `dp` 与色值。
- 现状审计与文档冲突清单：`research/product-audit.md`。

## 本轮要改什么

1. 按《前端重构文档》收敛文档口径（进行中）。
2. 对 Figma 稿做 UI / UX 设计，对齐《前端重构文档》+ `android/DESIGN.md` v2。
3. 补齐 `research/product-audit.md` §7.2 / §7.3 列出的前端与后端缺口（需先确认该文件 §4 的待决策项）。
