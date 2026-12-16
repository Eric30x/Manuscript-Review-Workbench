package com.newsreview.workbench

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.newsreview.workbench.data.*
import com.newsreview.workbench.domain.docx.DocxContent
import com.newsreview.workbench.domain.docx.DocxReader
import com.newsreview.workbench.domain.docx.DocxWriter
import com.newsreview.workbench.domain.model.*
import com.newsreview.workbench.ui.theme.AppType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val KEY_DOCUMENT_FONT = "document_font_index"
private const val CLOUD_URL = "https://moke-test.tailf0820d.ts.net"
private const val KEY_SERVER_ADDRESS = "server_address"
private const val KEY_SERVER_PASSWORD = "server_password"

/**
 * 工作台全局 ViewModel：统一承接在线后端（FastAPI + DeepSeek）与离线演示模式，
 * 包含角色无缝切换、草稿防丢暂存、异步 AI 核验轮询、版本 Diff、词库管理、消息收件箱与签发导出。
 */
class WorkbenchViewModel(private val app: Application) : AndroidViewModel(app) {

    private val repo: WorkbenchRepository = WorkbenchRepository.shared
    private val draftCache = DraftCache(app)
    private val localContacts = TeamContactService(AndroidPrefsTeamContactStorage(app))

    val state: StateFlow<WorkbenchState> = repo.state
    private val settings = app.getSharedPreferences("workbench", 0)
    private var server: WorkbenchApi? = null
    // Only reuse a demo password saved for this exact service.
    private var savedPassword: String = if (settings.getString(KEY_SERVER_ADDRESS, null) == CLOUD_URL) {
        settings.getString(KEY_SERVER_PASSWORD, "").orEmpty()
    } else {
        settings.edit().remove(KEY_SERVER_PASSWORD).remove(KEY_SERVER_ADDRESS).apply()
        ""
    }
    private var checkPollJob: Job? = null

    init {
        repo.setTeamMembers(localContacts.getTeamMembers())
    }

    val serverPasswordSaved: String
        get() = savedPassword

    private val _documentFontIndex = MutableStateFlow(
        settings.getInt(KEY_DOCUMENT_FONT, AppType.documentDefaultIndex)
    )
    val documentFontIndex: StateFlow<Int> = _documentFontIndex.asStateFlow()

    fun setDocumentFontIndex(index: Int) {
        val clamped = index.coerceIn(0, AppType.documentSizes.lastIndex)
        settings.edit().putInt(KEY_DOCUMENT_FONT, clamped).apply()
        _documentFontIndex.value = clamped
    }

    val roleNames: Map<Role, String> = Role.entries.associateWith { it.displayName }

    // ---------------------------------------------------------------- 草稿防丢暂存

    fun saveDraftCache(key: String, title: String, body: String, note: String = "") =
        draftCache.save(key, title, body, note)

    fun loadDraftCache(key: String): SavedDraft? = draftCache.load(key)

    fun clearDraftCache(key: String) = draftCache.clear(key)

    // ---------------------------------------------------------------- 登录与角色无缝切换

    fun login(role: Role) = repo.login(role)

    fun loginServer(
        role: Role?,
        password: String,
        account: String? = null,
        onReady: () -> Unit = {}
    ) {
        val url = CLOUD_URL
        val api = WorkbenchApi(url)
        runNetwork(
            call = {
                val member = if (account != null) api.loginMember(account, password) else {
                    api.login(requireNotNull(role), password)
                    null
                }
                val accounts = runCatching { api.accounts() }.getOrDefault(defaultAccounts())
                val articles = api.articles()
                val inbox = runCatching { api.inbox() }.getOrDefault(emptyList())
                val contacts = api.teamMembers()
                val applySession: () -> Unit = {
                    repo.useServer(member?.role ?: requireNotNull(role), url, articles, accounts, inbox, contacts, member)
                }
                applySession
            },
            onSuccess = { applySession ->
                val prefs = settings.edit().putString(KEY_SERVER_ADDRESS, url)
                if (account == null) {
                    prefs.putString(KEY_SERVER_PASSWORD, password)
                    savedPassword = password
                }
                prefs.apply()
                checkPollJob?.cancel()
                server = api
                applySession()
                loadLexiconSilent()
                onReady()
            }
        )
    }

    /**
     * 一键切换角色（写稿人 / 编辑 / 指导老师 / 负责人）：
     * - 离线模式瞬间切换；
     * - 联机模式自动使用当前会话口令重新鉴权，刷新稿件列表、收件箱和词库权限。
     */
    fun switchRole(role: Role, onSwitched: () -> Unit = {}) {
        if (state.value.role == role && state.value.activeMember == null) {
            onSwitched()
            return
        }
        val api = server
        if (api == null) {
            repo.login(role)
            notify("已切换身份：${role.displayName}（${role.label}）")
            onSwitched()
            return
        }
        if (state.value.activeMember != null) {
            notify("请退出当前账号后重新登录")
            return
        }
        loginServer(role, savedPassword, onReady = onSwitched)
    }

    /**
     * 切换体验身份（支持内置 4 角色与团队通讯录新增/新建成员），
     * 便于前端完整演示「A 添加 B → A 送审给 B → 切到 B 视角看到待办」闭环。
     */
    fun switchToIdentity(identity: SwitchableIdentity, onSwitched: () -> Unit = {}) {
        val member = identity.teamMember
        if (member == null) {
            switchRole(identity.role, onSwitched)
            return
        }
        val current = state.value
        if (current.activeMember?.id == member.id && current.userName == member.name) {
            onSwitched()
            return
        }
        if (server == null) {
            repo.switchToMember(member)
            notify("已切换身份：${member.name}（${member.title}）")
            onSwitched()
            return
        }
        notify("请使用该成员的账号和口令登录")
    }

    /** 在稿件详情底部一键切到当前处理人视角（支持通讯录新加成员）。 */
    fun switchToHandler(handlerName: String?, fallbackRole: Role, onSwitched: () -> Unit = {}) {
        val cleanName = handlerName?.trim().orEmpty()
        if (cleanName.isNotEmpty()) {
            val matchedIdentity = state.value.switchableIdentities.firstOrNull { it.name == cleanName }
            if (matchedIdentity != null) {
                switchToIdentity(matchedIdentity, onSwitched)
                return
            }
            val matchedMember = state.value.teamMembers.firstOrNull { it.name == cleanName }
            if (matchedMember != null && server != null) {
                notify("请使用该成员的账号和口令登录")
                return
            }
            if (matchedMember != null) {
                repo.switchToMember(matchedMember)
                notify("已切换身份：${matchedMember.name}（${matchedMember.title}）")
                onSwitched()
                return
            }
        }
        switchRole(fallbackRole, onSwitched)
    }

    // ---------------------------------------------------------------- 团队通讯录（全局单一事实源）

    fun refreshTeamMembers() {
        val api = server
        if (api == null) {
            repo.setTeamMembers(localContacts.getTeamMembers())
            return
        }
        runNetwork(api::teamMembers) { if (server === api) repo.setTeamMembers(it) }
    }

    suspend fun searchDirectoryUsers(keyword: String): List<DirectoryUser> {
        val api = server ?: return localContacts.searchUsers(keyword)
        if (keyword.isBlank()) return emptyList()
        return withContext(Dispatchers.IO) { api.searchTeamDirectory(keyword) }
    }

    fun addTeamMember(
        payload: AddTeamMemberPayload,
        onResult: (Result<TeamMember>) -> Unit = {}
    ) {
        val api = server
        if (api == null) {
            val result = runCatching { localContacts.addTeamMember(payload) }
            if (result.isSuccess) repo.setTeamMembers(localContacts.getTeamMembers())
            onResult(result)
            return
        }
        runNetwork(
            call = { api.addTeamMember(payload) },
            onSuccess = { member ->
                if (server === api) {
                    repo.setTeamMembers(listOf(member) + state.value.teamMembers.filterNot { it.id == member.id })
                    onResult(Result.success(member))
                }
            },
            onError = { onResult(Result.failure(IllegalStateException(it))) }
        )
    }

    fun removeTeamMember(memberId: String, onDone: () -> Unit = {}) {
        val api = server
        if (api == null) {
            if (localContacts.removeTeamMember(memberId)) {
                repo.setTeamMembers(localContacts.getTeamMembers())
                notify("已移除该团队成员")
                onDone()
            }
            return
        }
        runNetwork({ api.removeTeamMember(memberId) }) {
            if (server === api) {
                repo.setTeamMembers(state.value.teamMembers.filterNot { it.id == memberId })
                notify("已移除该团队成员")
                onDone()
            }
        }
    }

    fun logout() {
        checkPollJob?.cancel()
        if (server == null) repo.logout() else repo.leaveServer()
        server = null
    }

    fun refresh() {
        val api = server ?: return
        runNetwork(
            call = {
                val articles = api.articles()
                val inbox = runCatching { api.inbox() }.getOrDefault(emptyList())
                Pair(articles, inbox)
            },
            onSuccess = { (articles, inbox) ->
                repo.refreshRemote(articles)
                repo.setInbox(inbox)
            }
        )
    }

    fun refreshInbox() {
        val api = server ?: return
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { api.inbox() } }
                .onSuccess { repo.setInbox(it) }
        }
    }

    fun openArticle(id: String, onReady: () -> Unit) {
        val api = server
        if (api == null) {
            onReady()
        } else {
            runNetwork({ api.article(id) }) { article ->
                repo.updateRemote(article)
                onReady()
            }
        }
    }

    fun openHistoricalParagraph(id: String, version: Int, index: Int, onReady: (String) -> Unit) {
        val api = server ?: return
        runNetwork({ api.originalParagraph(id, version, index) }, onReady)
    }

    // ---------------------------------------------------------------- 新建稿件（文本 / 模板 / Word）

    fun createFromText(
        title: String,
        paragraphs: List<String>,
        replaceLocalId: String? = null,
        onCreated: (String) -> Unit
    ) {
        val cleanTitle = title.trim().ifBlank { "未命名稿件" }
        val cleanParagraphs = paragraphs.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanParagraphs.isEmpty()) {
            notify("正文不能为空，先写几句吧")
            return
        }
        val api = server
        if (api == null) {
            val id = repo.importFromDocx(cleanTitle, cleanParagraphs, note = "在线起草")
            replaceLocalId?.let { repo.removeArticle(it) }
            notify("已创建草稿，可随时呼唤小墨检查")
            onCreated(id)
            return
        }
        runNetwork(
            call = {
                val id = api.createFromText(cleanTitle, cleanParagraphs)
                api.article(id)
            },
            onSuccess = { article ->
                replaceLocalId?.let { repo.removeArticle(it) }
                repo.updateRemote(article)
                notify("已创建草稿《${article.title}》")
                onCreated(article.id)
            }
        )
    }

    fun createFromTemplate(template: ArticleTemplate, onCreated: (String) -> Unit) =
        createFromText(template.title, template.paragraphs, onCreated = onCreated)

    fun createBlankArticle(): String = repo.importFromDocx("未命名稿件", listOf(""))

    fun importSampleDocx(onDone: (String?) -> Unit = {}): String? {
        val api = server
        if (api != null) {
            runNetwork(
                call = {
                    val bytes = app.assets.open(DemoData.SAMPLE_DOCX_ASSET).use { it.readBytes() }
                    val id = api.upload(
                        WordUpload("校园开放日样例稿.docx") { bytes.inputStream() },
                        emptyList()
                    )
                    api.article(id)
                },
                onSuccess = { article ->
                    repo.updateRemote(article)
                    notify("已上传演示样例《${article.title}》")
                    onDone(article.id)
                },
                onError = { onDone(null) }
            )
            return null
        }
        val id = runCatching {
            val stream = app.assets.open(DemoData.SAMPLE_DOCX_ASSET)
            val content = DocxReader.read(stream)
            val title = content.title ?: "未命名稿件"
            repo.notify(importSummary("已解析 Word", content))
            repo.importFromDocx(title, content.paragraphs, content.tables, content.images, note = "导入演示样例")
        }.getOrElse {
            repo.notify("解析失败：${it.message}")
            null
        }
        onDone(id)
        return id
    }

    fun importDocx(uri: Uri, onDone: (String?) -> Unit) {
        val api = server
        if (api != null) {
            uploadWord(uri, emptyList(), id = null) { id -> onDone(id) }
            return
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    val displayName = app.contentResolver.query(
                        uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                    )?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "导入稿件.docx"
                    require(displayName.endsWith(".docx", ignoreCase = true)) { "请选择 .docx 文件：$displayName" }
                    val stream = app.contentResolver.openInputStream(uri) ?: error("无法读取：$displayName")
                    val content = DocxReader.read(stream)
                    Triple(displayName, content.title, content)
                }
            }
            outcome.onSuccess { (displayName, docTitle, content) ->
                repo.notify(importSummary("已导入 $displayName", content))
                onDone(
                    repo.importFromDocx(
                        docTitle ?: displayName.removeSuffix(".docx"),
                        content.paragraphs,
                        content.tables,
                        content.images,
                        note = "导入 $displayName"
                    )
                )
            }.onFailure {
                repo.notify("解析失败：${it.message}")
                onDone(null)
            }
        }
    }

    private fun importSummary(prefix: String, content: DocxContent): String {
        val parts = mutableListOf("${content.paragraphs.size} 段")
        if (content.tables.isNotEmpty()) parts.add("${content.tables.size} 张表")
        if (content.images.isNotEmpty()) parts.add("${content.images.size} 张图")
        val head = "$prefix：" + parts.joinToString("、")
        return if (content.revisions.isEmpty()) head
        else "$head，识别到 ${content.revisions.size} 处修订"
    }

    fun uploadWord(manuscript: Uri, materials: List<Uri>, id: String?, onReady: (String) -> Unit) {
        val api = server ?: return
        repo.setUploadError(null)
        runNetwork(
            call = {
                val articleId = api.upload(word(manuscript), materials.map(::word), id)
                api.article(articleId)
            },
            onSuccess = { article ->
                repo.updateRemote(article)
                onReady(article.id)
            },
            onError = { message -> repo.setUploadError(message) }
        )
    }

    private fun word(uri: Uri): WordUpload {
        val resolver = app.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "稿件.docx"
        require(name.endsWith(".docx", ignoreCase = true) || name.endsWith(".xlsx", ignoreCase = true)) {
            "请选择 .docx 或 .xlsx 文件：$name"
        }
        return WordUpload(name) { resolver.openInputStream(uri) ?: error("无法读取：$name") }
    }

    fun saveRevision(
        id: String,
        title: String,
        pushText: String,
        paragraphs: List<String>,
        note: String,
        onSaved: () -> Unit
    ) {
        val api = server
        if (api == null) {
            repo.saveRevision(id, title, pushText, paragraphs, note)
            draftCache.clear("edit-$id")
            notify("已保存新版本")
            onSaved()
            return
        }
        val article = state.value.article(id) ?: return
        val baseVersion = article.latestVersionNo ?: 1
        runNetwork(
            call = { api.updateContent(id, title, paragraphs, baseVersion, note) },
            onSuccess = { updated ->
                repo.updateRemote(updated)
                draftCache.clear("edit-$id")
                notify("已保存并同步到云端")
                onSaved()
            }
        )
    }

    // ---------------------------------------------------------------- AI 异步检查（驱动小墨动画）

    fun runAiCheck(id: String) {
        val article = state.value.article(id) ?: return
        if (article.status == ArticleStatus.SIGNED) {
            notify("已终审签发，终稿已锁定")
            return
        }
        checkPollJob?.cancel()
        repo.setCheckError(null)
        val api = server

        if (api == null) {
            // 离线演示态：跑真实本地规则引擎 + 清晰阶段提示，让小墨动起来
            checkPollJob = viewModelScope.launch {
                val ver = article.latestVersionNo ?: 1
                val stages = listOf(
                    Triple("PARSE", "读取稿件正文与段落结构…", 0.18f),
                    Triple("RULES", "扫描错别字、错敏词与规范用语…", 0.52f),
                    Triple("EVIDENCE", "核对人名、时间与人数统计口径…", 0.84f),
                    Triple("MERGE", "整理核验建议与原文定位…", 0.96f)
                )
                for ((stage, label, prog) in stages) {
                    repo.setActiveCheckJob(
                        CheckJobStatus("local-$id", id, ver, "RUNNING", stage, label, prog)
                    )
                    delay(320)
                }
                repo.recheckLocal(id)
                val doneArticle = state.value.article(id)
                val found = doneArticle?.openFindingCount ?: 0
                repo.setActiveCheckJob(
                    CheckJobStatus(
                        "local-$id", id, ver, "DONE", "MERGE",
                        if (found == 0) "全文未发现明显疑点" else "核验完成，发现 $found 处待关注",
                        1f, found = found, ruleCount = found
                    )
                )
                delay(1200)
                repo.setActiveCheckJob(null)
            }
            return
        }

        // 联机模式：启动后台 check-jobs 并轮询实时进度
        checkPollJob = viewModelScope.launch {
            try {
                val initial = withContext(Dispatchers.IO) { api.startCheckJob(id) }
                repo.setActiveCheckJob(initial)
                var current = initial
                while (current.status == "RUNNING") {
                    delay(650)
                    current = withContext(Dispatchers.IO) { api.pollCheckJob(current.jobId) }
                    repo.setActiveCheckJob(current)
                }
                if (current.status == "FAILED") {
                    val err = current.error ?: "AI 核验失败，请稍后重试"
                    repo.setCheckError(err)
                    notify(err)
                } else {
                    val updated = withContext(Dispatchers.IO) { api.article(id) }
                    repo.updateRemote(updated)
                    if (current.degraded && !current.aiError.isNullOrBlank()) {
                        notify(current.aiError)
                    } else {
                        val open = updated.openFindingCount
                        notify(if (open == 0) "小墨核验完成：全文表现稳健" else "小墨核验完成：共 $open 处建议关注")
                    }
                }
                delay(1400)
                repo.setActiveCheckJob(null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: "启动 AI 核验失败"
                repo.setCheckError(msg)
                repo.setActiveCheckJob(null)
                notify(msg)
            }
        }
    }

    fun check(id: String) = runAiCheck(id)
    fun retryCheck(id: String) = runAiCheck(id)

    fun setIssueDisposition(
        articleId: String,
        issueId: String,
        state: String,
        note: String = ""
    ) {
        val api = server
        if (api == null) {
            repo.setIssueDispositionLocal(articleId, issueId, state, note)
            if (state == "IGNORED") notify("已忽略该提示")
            return
        }
        runNetwork(
            call = { api.setDisposition(articleId, issueId, state, note) },
            onSuccess = { result ->
                repo.updateRemote(result.article)
                if (result.lexiconPromoted || state == "IGNORED") {
                    loadLexiconSilent()
                }
                if (state == "IGNORED") notify("已忽略该提示")
            }
        )
    }

    fun applySuggestion(id: String, findingId: String) = recordAdoption(id, findingId, "ADOPT", apply = true)

    fun recordAdoption(
        id: String,
        findingId: String,
        mode: String,
        paragraph: Int? = null,
        quote: String? = null,
        suggestion: String? = null,
        apply: Boolean = (mode == "ADOPT" || mode == "UNDO"),
        replacement: String? = null
    ) {
        val api = server
        if (api == null) {
            repo.recordAdoption(id, findingId, mode, replacement)
            when (mode) {
                "ADOPT" -> notify("已改入正文并留痕")
                "UNDO" -> notify("已撤销修改并还原原句")
            }
            return
        }
        val article = state.value.article(id) ?: return
        val finding = article.findings.firstOrNull { it.id == findingId }
        val resolvedReplacement = replacement ?: finding?.directReplacement
        val shouldApply = apply && (mode == "UNDO" || resolvedReplacement != null)
        runNetwork(
            call = {
                api.recordAdoption(
                    article = article,
                    issueId = findingId,
                    mode = mode,
                    paragraph = paragraph ?: finding?.paragraphIndex,
                    quote = quote ?: finding?.quote,
                    suggestion = suggestion ?: finding?.suggestions?.firstOrNull(),
                    apply = shouldApply,
                    replacement = resolvedReplacement
                )
            },
            onSuccess = { result ->
                repo.updateRemote(result.article)
                if (result.lexiconPromoted || mode == "ADOPT") {
                    loadLexiconSilent()
                }
                when (mode) {
                    "ADOPT" -> notify(if (shouldApply) "已一键改入正文并留痕" else "已登记采纳")
                    "UNDO" -> notify("已撤销修改并还原原句")
                    "COPY" -> notify("已复制修改建议")
                }
            }
        )
    }

    fun setFindingIgnored(id: String, findingId: String, ignored: Boolean) =
        setIssueDisposition(id, findingId, if (ignored) "IGNORED" else "OPEN")

    // ---------------------------------------------------------------- 动态审稿链动作

    fun submit(id: String, nextReviewer: TeamMember? = null, onSent: () -> Unit = {}) {
        val api = server
        if (api == null) {
            repo.submit(id, nextReviewer?.name)
            notify("已提交送审")
            onSent()
            return
        }
        val article = state.value.article(id) ?: return
        val action = if (article.status == ArticleStatus.RETURNED) "RESUBMIT" else "SUBMIT"
        runNetwork(
            call = { api.action(article, action, nextReviewerId = nextReviewer?.id.takeUnless { action == "RESUBMIT" }) },
            onSuccess = { updated ->
                repo.updateRemote(updated)
                refreshInbox()
                notify("已提交送审")
                onSent()
            }
        )
    }

    fun withdraw(id: String) {
        val api = server
        if (api == null) {
            repo.withdraw(id)
            notify("已撤回送审，可继续修改")
            return
        }
        val article = state.value.article(id) ?: return
        runNetwork(
            call = { api.action(article, "WITHDRAW") },
            onSuccess = { updated ->
                repo.updateRemote(updated)
                notify("已撤回送审")
            }
        )
    }

    fun reviewers(onReady: (List<ReviewerOption>) -> Unit) {
        val api = server
        if (api == null) {
            onReady(
                Role.entries.filter { it.isReviewer }.map { ReviewerOption(it.name, it.displayName) }
            )
            return
        }
        runNetwork(api::reviewers, onReady)
    }

    fun deleteDraft(id: String, onDone: () -> Unit = {}) {
        val api = server
        if (api == null) {
            repo.deleteDraft(id)
            notify("已删除草稿")
            onDone()
            return
        }
        runNetwork({ api.deleteDraft(id) }) {
            repo.removeArticle(id)
            notify("已删除草稿")
            onDone()
        }
    }

    fun passToNext(id: String, nextReviewer: TeamMember? = null, note: String = "", onDone: () -> Unit = {}) {
        if (server == null) {
            if (repo.passToNext(id, nextReviewer?.name)) {
                notify("已通过并转交下一审")
                onDone()
            }
        } else {
            reviewAction(id, "PASS", note = note, nextReviewerId = nextReviewer?.id) {
                notify("已通过并转交下一审")
                onDone()
            }
        }
    }

    fun returnToWriter(id: String, note: String, paragraph: Int? = null, quote: String? = null) {
        if (server == null) {
            repo.returnToWriter(id, note, paragraph, quote)
            notify("已退回给写稿人修改")
        } else {
            reviewAction(id, "RETURN", note, paragraph, quote) {
                notify("已退回给写稿人修改")
            }
        }
    }

    fun sign(id: String, onSigned: () -> Unit = {}) {
        if (server == null) {
            repo.sign(id)
            notify("已终审签发并生成动态署名行")
            onSigned()
        } else {
            reviewAction(id, "SIGN") {
                notify("已终审签发并锁定终稿")
                onSigned()
            }
        }
    }

    fun addComment(id: String, paragraphIndex: Int?, anchor: String?, text: String) {
        if (server == null) {
            repo.addComment(id, paragraphIndex, anchor, text)
            notify("已添加批注")
        } else {
            reviewAction(id, "COMMENT", text, paragraphIndex, anchor) {
                notify("已添加批注")
            }
        }
    }

    fun setCommentStatus(id: String, commentId: String, status: CommentStatus) =
        repo.setCommentStatus(id, commentId, status)

    private fun reviewAction(
        id: String,
        action: String,
        note: String = "",
        paragraph: Int? = null,
        quote: String? = null,
        nextReviewerId: String? = null,
        onDone: () -> Unit = {}
    ) {
        val api = server ?: return
        val article = state.value.article(id) ?: return
        runNetwork(
            call = { api.action(article, action, note, paragraph, quote, nextReviewerId) },
            onSuccess = { updated ->
                repo.updateRemote(updated)
                refreshInbox()
                onDone()
            }
        )
    }

    // ---------------------------------------------------------------- 版本对比、词库与演示重置

    fun loadDiff(articleId: String, fromVersion: Int, toVersion: Int, onResult: (VersionDiff?) -> Unit) {
        val api = server
        if (api == null) {
            onResult(repo.computeLocalDiff(articleId, fromVersion, toVersion))
            return
        }
        runNetwork(
            call = { api.diff(articleId, fromVersion, toVersion) },
            onSuccess = onResult,
            onError = { onResult(null) }
        )
    }

    fun loadLexicon() {
        val api = server ?: return
        runNetwork(
            call = {
                val payload = api.lexicon()
                val log = runCatching { api.lexiconLog() }.getOrDefault(emptyList())
                Pair(payload, log)
            },
            onSuccess = { (payload, log) ->
                repo.setLexicon(payload.entries, payload.canEdit, payload.feedbackCount)
                repo.setLexiconLog(log)
            }
        )
    }

    private fun loadLexiconSilent() {
        val api = server ?: return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val payload = api.lexicon()
                    val log = runCatching { api.lexiconLog() }.getOrDefault(emptyList())
                    Pair(payload, log)
                }
            }.onSuccess { (payload, log) ->
                repo.setLexicon(payload.entries, payload.canEdit, payload.feedbackCount)
                repo.setLexiconLog(log)
            }
        }
    }

    fun addLexiconEntry(
        word: String,
        suggestion: String,
        replacement: String?,
        note: String,
        category: String,
        level: String,
        onDone: () -> Unit = {}
    ) {
        val api = server
        if (api == null) {
            repo.addLexiconLocal(word, suggestion, replacement, note, category, level)
            notify("已添加词条「$word」")
            onDone()
            return
        }
        runNetwork(
            call = {
                api.addLexicon(word, suggestion, replacement, note, category, level)
                val payload = api.lexicon()
                val log = runCatching { api.lexiconLog() }.getOrDefault(emptyList())
                Pair(payload, log)
            },
            onSuccess = { (payload, log) ->
                repo.setLexicon(payload.entries, payload.canEdit, payload.feedbackCount)
                repo.setLexiconLog(log)
                notify("已添加词条「$word」并记录留痕")
                onDone()
            }
        )
    }

    fun deleteLexiconEntry(entryId: String) {
        val api = server
        if (api == null) {
            repo.deleteLexiconLocal(entryId)
            notify("已删除词条")
            return
        }
        runNetwork(
            call = {
                api.deleteLexicon(entryId)
                val payload = api.lexicon()
                val log = runCatching { api.lexiconLog() }.getOrDefault(emptyList())
                Pair(payload, log)
            },
            onSuccess = { (payload, log) ->
                repo.setLexicon(payload.entries, payload.canEdit, payload.feedbackCount)
                repo.setLexiconLog(log)
                notify("已删除词条并留痕")
            }
        )
    }

    fun resetDemoData(onDone: () -> Unit = {}) {
        val api = server
        if (api == null) {
            repo.resetLocalDemo(keepRole = state.value.role)
            notify("已重置内置演示稿件")
            onDone()
            return
        }
        runNetwork(
            call = {
                val seeded = api.resetDemo()
                val articles = api.articles()
                val inbox = runCatching { api.inbox() }.getOrDefault(emptyList())
                Triple(seeded, articles, inbox)
            },
            onSuccess = { (seeded, articles, inbox) ->
                repo.refreshRemote(articles)
                repo.setInbox(inbox)
                loadLexiconSilent()
                notify("已重置演示环境（共 $seeded 篇测试稿件）")
                onDone()
            }
        )
    }

    // ---------------------------------------------------------------- 导出与辅助

    fun exportSigned(article: Article, onReady: (File) -> Unit) {
        val api = server
        if (api == null) {
            exportDemo(article)?.let(onReady)
        } else {
            runNetwork({
                val dir = File(app.getExternalFilesDir(null), "export").apply { mkdirs() }
                val name = article.title.map { if (it in "\\/:*?\"<>|") '_' else it }.joinToString("").take(80)
                File(dir, "$name-签发版.docx").also { api.downloadSigned(article, it) }
            }, onReady)
        }
    }

    private fun exportDemo(article: Article): File? = runCatching {
        val dir = File(app.getExternalFilesDir(null), "export").apply { mkdirs() }
        val safeName = article.title.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val target = File(dir, "$safeName-签发版.docx")
        val signerLine = article.signedLine
        val meta = buildString {
            append("版本：")
            append(article.versionLabel)
            article.timeline.lastOrNull { it.action == ActorAction.SIGN }?.let {
                append("　签发时间：")
                append(com.newsreview.workbench.ui.formatTime(it.at))
            }
        }
        DocxWriter.write(target, article.title, article.paragraphs, signerLine, meta)
        repo.notify("已导出签发版：${target.name}")
        target
    }.getOrElse {
        repo.notify("导出失败：${it.message}")
        null
    }

    fun requestParagraphJump(id: String, paragraph: Int) = repo.requestParagraphJump(id, paragraph)
    fun consumeParagraphJump() = repo.consumeParagraphJump()
    fun consumeNotice() = repo.consumeNotice()
    fun clearUploadError() = repo.setUploadError(null)
    fun notify(message: String) = repo.notify(message)
    fun reportOf(id: String) = repo.reportOf(id)

    private fun <T> runNetwork(call: () -> T, onSuccess: (T) -> Unit) = runNetwork(call, onSuccess, null)

    private fun <T> runNetwork(call: () -> T, onSuccess: (T) -> Unit, onError: ((String) -> Unit)?) {
        if (state.value.busy) return
        repo.setBusy(true)
        viewModelScope.launch {
            try {
                onSuccess(withContext(Dispatchers.IO) { call() })
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val message = error.message ?: "请求失败，请检查网络或重试"
                notify(message)
                onError?.invoke(message)
            } finally {
                repo.setBusy(false)
            }
        }
    }
}
