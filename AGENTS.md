# 项目说明（给 AI 编码助手）

## 技术栈（不要更换）

- Android 客户端：Kotlin + Jetpack Compose，minSdk 26
- 后端：FastAPI（Python），AI 核验走 DeepSeek
- 目录：`android/`（App）、`backend/`（服务）、`docs/`、`research/`

## 硬性约束

- 不要更换技术栈，不要引入跨平台框架（Flutter / React Native 等）。
- 改造期间后端接口保持向后兼容，新增字段一律可选。
- 绝不提交密钥；`backend/.env` 已被 gitignore，任何输出里密钥一律掩码。

## 本轮要改什么

待补：队友会提供《功能更改文档》，拿到后替换本节。
