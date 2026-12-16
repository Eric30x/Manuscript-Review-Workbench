# 墨核 · AI 新闻稿审稿工作台

墨核是一款原生 Android 应用。写稿人可以导入 Word 或在线起草，借助小墨核对原文和参考材料，再从通讯录选择审稿人。退稿后可直接修改正文，沿原审核链重提。签发后，系统锁定终稿并按实际审核链生成署名。

**已有团队提供的新版 APK？** 在 Android 8.0（API 26）或更高版本的手机上安装，打开墨核，选择下列入口即可。联机地址已内置，无需在电脑上启动服务、连接同一 Wi-Fi 或手填服务器地址。

## 选择登录方式

| 入口 | 怎么进入 | 适合做什么 |
| --- | --- | --- |
| 联机演示 | 选择写稿人、编辑、指导老师或负责人，输入团队提供的演示口令 | 切换角色，演示云端核验、送审、退回和签发 |
| 成员登录 | 输入成员账号和成员口令 | 用个人身份处理分派给自己的稿件，与团队协作 |
| 本地演示 | 选择体验角色，直接进入 | 离线体验内置样例和本地规则检查，操作不会同步到团队云端 |

首次体验可选「本地演示」。要验证多人协作，请让参与者使用同一个云端服务，分别登录自己的账号。联机演示请使用虚构稿件。

### 联机遇到问题

当前客户端内置的服务地址为 `https://moke-test.tailf0820d.ts.net`。联机演示和成员登录都使用该地址。

- **仍然要求填写地址**：确认安装的是内置云端地址的新版 APK。
- **连接失败**：用手机浏览器打开[云端健康检查](https://moke-test.tailf0820d.ts.net/health)。返回 `"status": "ok"` 表示手机可以连接服务。若打不开，请管理员检查服务状态和网络开放方式。使用 Tailscale Serve 时，手机需要接入获准访问的私网。使用 Funnel 对外开放时，可通过普通互联网访问。
- **可以连接但登录失败**：检查入口与口令是否匹配。成员账号使用自己的口令。若团队单独配置了负责人口令，演示负责人需使用该口令。
- **能登录但无法深度核验**：请管理员检查后端的 `DEEPSEEK_API_KEY`。`ai_ready` 仅表示已配置密钥，实际调用还取决于模型服务是否可用。

## 从投稿到签发

以「校园开放日」为例，下面演示一次退回、修改和重提。审核层级由实际选人顺序决定。

| 步骤 | 操作 | 结果 |
| --- | --- | --- |
| 1. 投稿 | 写稿人在工作台点「导入 Word」或「新建稿件」，添加报名统计、签到汇总等参考材料 | 在稿件库中打开草稿，核对正文和附件 |
| 2. 核验 | 打开小墨 AI 审稿台，展开「查看依据」，点「定位」回到原句 | 对照材料区分报名人数和实际到场人数，由写稿人决定是否采纳建议 |
| 3. 送审 | 从团队通讯录选编辑，确认送审。编辑在「待我处理」中审阅，选择指导老师继续审核 | 首次送审生成第 1 版。系统排除本人、写稿人及已在链中的成员，防止重复指派 |
| 4. 退回 | 指导老师针对人数表述批注并退回 | 写稿人看到退改意见，可定位到对应原句 |
| 5. 重提 | 写稿人在线编辑，点「保存并让小墨检查」，复核后确认重新送审 | 生成第 2 版，回到退回人处。已通过的环节无需重审，可查看版本差异 |
| 6. 签发 | 有签发权限的审稿人确认终稿，签发后导出 Word | 终稿锁定，文末按实际审核链署名，可回查版本、批注和流转记录 |

## 构建与部署

使用团队云端的普通用户可以跳过以下内容。

- **构建安卓客户端**：用 Android Studio 打开 [android](android/) 目录，安装 Android SDK 35，完成 Gradle 同步后运行 Debug 版或构建 APK。
- **自建云端**：按[云服务器部署指南](deploy/README.md)部署 FastAPI 并配置 HTTPS。密钥和服务端口令请保存在服务器环境配置中，不要提交到仓库。
- **更换服务地址**：修改 [WorkbenchViewModel.kt](android/app/src/main/java/com/newsreview/workbench/WorkbenchViewModel.kt) 中的 `CLOUD_URL`，填写手机可访问的 HTTPS 根地址，然后重新构建并安装 APK。启动另一套后端不会改变已安装客户端的连接地址。

### Windows 本地启动后端

以下命令用于开发和接口测试。

在仓库根目录打开 PowerShell。

```powershell
python -m pip install -r backend/requirements.txt
if (-not (Test-Path backend/.env)) { Copy-Item backend/.env.example backend/.env }
notepad backend/.env
```

在 `backend/.env` 填好自己的 `DEEPSEEK_API_KEY`，并设置 `WORKBENCH_DEMO_PASSWORD` 作为四个演示角色的登录口令。保存后运行：

```powershell
python backend/samples/make_sample_docs.py
python -m uvicorn backend.server.main:app --host 0.0.0.0 --port 8000
```

保持终端开着，在电脑浏览器打开 [健康检查](http://127.0.0.1:8000/health)。看到 `status` 为 `ok`，服务就已启动。`ai_ready` 为 `true` 表示后端已读取密钥。

默认用 `backend/data` 保存稿件、版本、退改意见和审核记录，重启可以继续使用。要使用 MySQL，先创建 `workbench` 数据库，设置 `WORKBENCH_MYSQL_URL`，再启动同一个后端进程。示例见 `backend/.env.example`。MySQL 保存元数据，Word 和每版检查结果仍保存在数据目录。开始正式联调时先选定存储方式，并保持数据库和数据目录的配置一致。

演示重置默认关闭。在使用独立数据目录和数据库的演示实例中，可设置 `WORKBENCH_ENABLE_DEMO_RESET=1` 并为 `WORKBENCH_DEMO_FINAL_PASSWORD` 配置与共用口令不同的负责人登录口令。以负责人身份登录后可重置，原稿件和元数据会归档到数据目录下的 `_trash`。

## 正式版号与安卓接口

首次送审成功生成第 1 版，每次重新送审成功增加 1。送审前上传或编辑 Word 只保存草稿修订。写稿人查看当前草稿，审核人在退回期间查看最近一次正式送审的稿件。

稿件列表、详情和审核动作响应的显示字段如下。

| 字段 | 含义 |
|---|---|
| `latest_version` | 当前可见正文的修订 ID。用于 `actions` 请求的 `version`、AI 核验和查询原文的 URL。 |
| `is_current_draft` | 当前可见正文是否尚未送审。 |
| `latest_submitted_version_no` | 最近一次正式送审的版号。首次送审前为 `null`。 |
| `versions[].submitted_no` | 详情及动作响应中，每条修订对应的正式版号。草稿修订为 `null`。 |

例如，第一次送审第 1 版后又上传两份草稿，最后一份修订的 ID 为 `3`。此时作者看到 `latest_version: 3`、`is_current_draft: true`、`latest_submitted_version_no: 1`。成功重提修订 `3` 后，后两个字段变为 `false` 和 `2`。历史批注中的 `comments[].version` 仍是修订 ID，可匹配 `versions[].version` 获取显示用的 `submitted_no`，并用该修订 ID 定位原文。`signed_version` 也是修订 ID。

已有稿件根据保存的送审与重提记录确定正式版号。部署时保留原数据目录与数据库即可。

## 团队通讯录接口

通讯录是当前登录账号的个人列表。直接添加、移除和创建成员都使用当前会话的 `Authorization: Bearer <token>`。成员账号和通讯录存放在 `WORKBENCH_DATA_DIR/team_contacts.sqlite3`。使用 MySQL 时，也需要随数据目录一起保留这个文件。

| 前端方法 | 接口 | 参数和返回值 |
|---|---|---|
| `getTeamMembers()` | `GET /api/contacts` | 返回 `{"count":1,"members":[{...}]}`，最近添加的成员排在前面。 |
| `searchUsers(keyword)` | `GET /api/contacts/search?keyword=...` | 按姓名或账号搜索，返回 `{"count":1,"users":[{...}]}`。每项额外含 `is_self`、`is_added`。 |
| `addTeamMember(payload)` | `POST /api/contacts` | 直加用 `{"member_id":"<成员 ID>"}`。创建并添加用 `{"name":"王老师","account":"wang.laoshi","initial_password":"<初始口令>","department":"融媒体中心","title":"指导老师"}`，后两项可省。返回 `{"added":true,"member":{...}}`，重复直加时返回 `added:false`。 |
| `removeTeamMember(memberId)` | `DELETE /api/contacts/{member_id}` | 返回 `{"removed":true}`。仅删除个人通讯录关系，已分派的稿件和审核历史继续保留。 |

成员对象包含 `id`、`account`、`name`、`department`、`title`、`role` 和 `can_review`。账号忽略大小写，可使用登录名或手机号。新建账号具备审稿权限，使用 `POST /api/session` 提交 `{"account":"wang.laoshi","password":"<初始口令>"}`，取得 `token`、`member_id`、`account`、`name` 和 `role`。原演示角色仍用 `role` 和 `password` 登录。

选人页可调用 `GET /api/reviewers?team=true&article_id={稿件ID}` 获取当前通讯录中的合格候选人。送审和转交在现有 `/api/manuscripts/{id}/actions` 请求中传 `next_reviewer_id`，值取成员 `id`。稿件详情的 `handler.member_id` 与 `chain[].member_id` 同样使用此 ID。后端校验联系人关系、自己、写稿人及已经在链的成员。稿件分派成功后，接收人可通过 `GET /api/manuscripts?pending=true` 查到待办。

## 开发验证

```powershell
python -m pytest -q backend/tests
```

默认用模拟 AI 结果验证服务端流程。要单独跑真实 DeepSeek 测试，请在运行测试的 PowerShell 设置 `RUN_LIVE_AI=1`，并将密钥设为该终端的 `DEEPSEEK_API_KEY` 环境变量。
