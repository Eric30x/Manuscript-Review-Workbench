# AI 新闻稿审稿工作台

用一篇校园新闻稿演示 Word 投稿、人数核验、三级审核、退回重提和签发下载。安卓端保留内置样例，也可以连接团队后端跑完整流程。

在 Ubuntu 云服务器上运行后端并提供 HTTPS，请参阅[云服务器部署](deploy/README.md)。

## Windows 启动后端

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

## 安卓真机

1. 在 Android Studio 打开仓库里的 `android` 目录，构建并运行 Debug 版。也可以直接安装与此版本对应的 Debug APK。
2. 电脑和手机连到同一个局域网。在电脑运行 `ipconfig`，找到当前网卡的 IPv4 地址。如果手机访问不了，在浏览器先试 `http://电脑IP:8000/health`，并检查 Windows 防火墙是否允许 Python 在本地专用网络接收入站连接。用 Android Studio 模拟器时，地址用 `http://10.0.2.2:8000`。
3. 把 `backend/samples/sample-docs/` 中四份 Word 放进手机的「下载」。在 App 角色选择页打开「连接团队后端」，填 `http://电脑IP:8000` 和自己设置的演示口令。这样后续操作都使用这个后端。切换角色后重新输入登录口令。如果已单独设置负责人口令，切换到负责人时使用该口令。

## 真机验收顺序

| 角色 | 操作 | 应看到的结果 |
|---|---|---|
| 写稿人 | 上传「稿件初稿.docx」，再选择「报名统计.docx」「签到汇总.docx」两份参考材料 | 「我的稿件」里出现草稿 |
| 写稿人 | 打开草稿，点右上角「AI 检查」→「一键 AI 检查」 | 核验指出「约200人到场」缺乏依据。展开材料能看到 200 人报名和 126 人签到，点「跳到原句」可定位 |
| 写稿人 → 编辑初审 | 作者回到稿件详情送审。切换为编辑，在「待我处理」打开该稿并通过 | 稿件进入指导老师二审 |
| 指导老师 | 在「待我处理」打开该稿，针对原句填写意见并「确认退回」 | 稿件变为「已退回」，意见记录原句和稿件版本 |
| 写稿人 | 在「已退回」点意见里的「定位原文」，再点「上传新版 Word」选择「稿件新版.docx」。运行核验并重新送审 | 第 2 版沿用原来的材料，核验页面可见上轮意见，新稿回到指导老师二审 |
| 指导老师 → 负责人 | 指导老师查第 1 版意见和第 2 版结果，确认无误后通过。切换负责人，确认签发 | 「已签发」可导出锁定的 Word，文末有三审署名 |
| 写稿人 | 退出再进 App，登录后打开稿件 | 能查到签发状态、两版稿件、意见和流转记录，并重新下载签发版 |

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
