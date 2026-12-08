package com.newsreview.workbench

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.newsreview.workbench.data.DemoData
import com.newsreview.workbench.data.WorkbenchRepository
import com.newsreview.workbench.data.WorkbenchApi
import com.newsreview.workbench.data.WordUpload
import com.newsreview.workbench.data.WorkbenchState
import com.newsreview.workbench.data.ReviewerOption
import com.newsreview.workbench.domain.docx.DocxReader
import com.newsreview.workbench.domain.docx.DocxWriter
import com.newsreview.workbench.domain.flow.ReviewFlow
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.CommentStatus
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.theme.AppType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val KEY_DOCUMENT_FONT = "document_font_index"

/**
 * 界面与业务之间的唯一接口。状态放在仓库里（StateFlow），这里只做转发与"需要 Context 的动作"。
 * 整个界面树共用一个实例（在 MainActivity 里创建），避免各页面各自 new 一份导致状态不同步。
 */
class WorkbenchViewModel(private val app: Application) : AndroidViewModel(app) {

    private val repo: WorkbenchRepository = WorkbenchRepository.shared

    val state: StateFlow<WorkbenchState> = repo.state
    private val settings = app.getSharedPreferences("workbench", 0)
    private var server: WorkbenchApi? = null
    val serverAddress: String get() = settings.getString("server_address", "").orEmpty()

    /** 正文字号档位（D-07）：15/17/19/21sp 四档，默认 17，只作用正文，本地持久化。 */
    private val _documentFontIndex = MutableStateFlow(
        settings.getInt(KEY_DOCUMENT_FONT, AppType.documentDefaultIndex)
    )
    val documentFontIndex: StateFlow<Int> = _documentFontIndex.asStateFlow()

    fun setDocumentFontIndex(index: Int) {
        val clamped = index.coerceIn(0, AppType.documentSizes.lastIndex)
        settings.edit().putInt(KEY_DOCUMENT_FONT, clamped).apply()
        _documentFontIndex.value = clamped
    }

    /** 演示用"角色 → 姓名"映射。接入账号系统后由后端给出。 */
    val roleNames: Map<Role, String> = DemoData.roleNames

    // ---------------------------------------------------------------- 会话

    fun login(role: Role) = repo.login(role)

    fun loginServer(role: Role, address: String, password: String, onReady: () -> Unit) {
        val url = address.trim().trimEnd('/')
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            notify("请输入完整的后端地址，例如 http://192.168.1.10:8000")
            return
        }
        val api = WorkbenchApi(url)
        runNetwork(
            call = {
                api.login(role, password)
                api.articles()
            },
            onSuccess = { articles ->
                settings.edit().putString("server_address", url).apply()
                server = api
                repo.useServer(role, articles)
                onReady()
            }
        )
    }

    fun logout() {
        if (server == null) repo.logout() else repo.leaveServer()
        server = null
    }

    fun refresh() {
        val api = server ?: return
        runNetwork(api::articles, repo::refreshRemote)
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

    private fun <T> runNetwork(call: () -> T, onSuccess: (T) -> Unit) = runNetwork(call, onSuccess, null)

    /** 带失败回调的重载：上传弹窗要把失败原因留在弹窗上，所以多一条 onError 通道。 */
    private fun <T> runNetwork(call: () -> T, onSuccess: (T) -> Unit, onError: ((String) -> Unit)?) {
        if (state.value.busy) return
        repo.setBusy(true)
        viewModelScope.launch {
            try {
                onSuccess(withContext(Dispatchers.IO) { call() })
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val message = error.message ?: "请求失败，请重试"
                notify(message)
                onError?.invoke(message)
            } finally {
                repo.setBusy(false)
            }
        }
    }
    fun consumeNotice() = repo.consumeNotice()

    /** 上传弹窗打开时清掉上一次的失败原因。 */
    fun clearUploadError() = repo.setUploadError(null)

    // ---------------------------------------------------------------- 写稿人

    /** 从内置样例 .docx 导入：走一遍真实的解析流程（zip + OOXML）。 */
    fun importSampleDocx(): String? = runCatching {
        val stream = app.assets.open(com.newsreview.workbench.data.DemoData.SAMPLE_DOCX_ASSET)
        val content = DocxReader.read(stream)
        val title = content.title ?: "未命名稿件"
        repo.notify(importSummary("已解析 Word", content))
        repo.importFromDocx(title, content.paragraphs, content.tables, content.images)
    }.getOrElse {
        repo.notify("解析失败：${it.message}")
        null
    }

    /** 从手机里选中的真实 .docx 导入（离线模式）。解析链路与内置样例一致：zip + OOXML。 */
    fun importDocx(uri: Uri, onDone: (String?) -> Unit) {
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
                        content.images
                    )
                )
            }.onFailure {
                repo.notify("解析失败：${it.message}")
                onDone(null)
            }
        }
    }

    /** 导入结果的一行回执：段 / 表 / 图 / 修订，有哪样报哪样。 */
    private fun importSummary(prefix: String, content: com.newsreview.workbench.domain.docx.DocxContent): String {
        val parts = mutableListOf("${content.paragraphs.size} 段")
        if (content.tables.isNotEmpty()) parts.add("${content.tables.size} 张表")
        if (content.images.isNotEmpty()) parts.add("${content.images.size} 张图")
        val head = "$prefix：" + parts.joinToString("、")
        return if (content.revisions.isEmpty()) head
        else "$head，识别到 ${content.revisions.size} 处修订（默认接受并留痕）"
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
        require(name.endsWith(".docx", ignoreCase = true)) { "请选择 .docx 文件：$name" }
        return WordUpload(name) { resolver.openInputStream(uri) ?: error("无法读取：$name") }
    }

    fun saveRevision(id: String, title: String, pushText: String, paragraphs: List<String>,
                     note: String, onSaved: () -> Unit) {
        val api = server
        if (api == null) {
            repo.saveRevision(id, title, pushText, paragraphs, note)
            onSaved()
            return
        }
        runNetwork({
            val file = File.createTempFile("revision-", ".docx", app.cacheDir)
            try {
                DocxWriter.write(file, "", paragraphs, null, null)
                api.upload(WordUpload("修改稿.docx") { file.inputStream() }, emptyList(), id, title, note)
                api.article(id)
            } finally {
                file.delete()
            }
        }) { article ->
            repo.updateRemote(article)
            onSaved()
        }
    }

    /** 新建空白稿件，建完直接进编辑页。 */
    fun createBlankArticle(): String = repo.importFromDocx("未命名稿件", listOf(""))

    /** 送审 / 重新送审。下一位审稿人由 PG-08 选人页选定（离线演示态可留空）。 */
    fun submit(id: String, nextReviewer: String? = null, onSent: () -> Unit = {}) {
        val api = server
        if (api == null) {
            repo.submit(id, nextReviewer)
            onSent()
        } else {
            val article = state.value.article(id) ?: return
            val action = if (article.status == ArticleStatus.RETURNED) "RESUBMIT" else "SUBMIT"
            runNetwork({ api.action(article, action, nextReviewer = nextReviewer) }) { updated ->
                repo.updateRemote(updated)
                onSent()
            }
        }
    }

    /** PG-08 送审选人名单。离线 / 演示态回落到内置审稿人，联机时读后端 /api/reviewers。 */
    fun reviewers(onReady: (List<ReviewerOption>) -> Unit) {
        val api = server
        if (api == null) {
            onReady(DemoData.reviewerPool())
            return
        }
        runNetwork(api::reviewers, onReady)
    }

    /** 删除本人草稿（§5.1）。后端会再判一次"是否本人 + 是否草稿"。 */
    fun deleteDraft(id: String, onDone: () -> Unit = {}) {
        val api = server
        if (api == null) {
            repo.deleteDraft(id)
            onDone()
            return
        }
        runNetwork({ api.deleteDraft(id) }) { onDone() }
    }

    fun check(id: String) {
        val api = server ?: return
        val article = state.value.article(id) ?: return
        repo.setCheckError(null)
        runNetwork({
            api.check(article)
            api.article(id)
        }, { updated ->
            repo.setCheckError(null)
            repo.updateRemote(updated)
        }, { message -> repo.setCheckError(message) })
    }

    /** AI 报告失败后点「重试」：沿用同一条检查入口。 */
    fun retryCheck(id: String) = check(id)

    /** AI 报告页「跳到原句」：记一个待处理跳转，回详情页消费，不重建页面。 */
    fun requestParagraphJump(id: String, paragraph: Int) = repo.requestParagraphJump(id, paragraph)
    fun consumeParagraphJump() = repo.consumeParagraphJump()

    // ---------------------------------------------------------------- 审核人

    /** 送下一审。AC-02／PG-08：下一位审稿人由选人页选定后传进来。 */
    fun passToNext(id: String, nextReviewer: String? = null) {
        if (server == null) repo.passToNext(id, nextReviewer)
        else reviewAction(id, "PASS", nextReviewer = nextReviewer)
    }

    fun returnToWriter(id: String, note: String, paragraph: Int? = null, quote: String? = null) {
        if (server == null) repo.returnToWriter(id, note)
        else reviewAction(id, "RETURN", note, paragraph, quote)
    }

    fun sign(id: String) {
        if (server == null) repo.sign(id) else reviewAction(id, "SIGN")
    }

    private fun reviewAction(id: String, action: String, note: String = "",
                             paragraph: Int? = null, quote: String? = null,
                             nextReviewer: String? = null) {
        val api = server ?: return
        val article = state.value.article(id) ?: return
        runNetwork(
            { api.action(article, action, note, paragraph, quote, nextReviewer) },
            repo::updateRemote
        )
    }
    fun addComment(id: String, paragraphIndex: Int?, anchor: String?, text: String) {
        if (server == null) repo.addComment(id, paragraphIndex, anchor, text)
        else reviewAction(id, "COMMENT", text, paragraphIndex, anchor)
    }

    fun setCommentStatus(id: String, commentId: String, status: CommentStatus) =
        repo.setCommentStatus(id, commentId, status)

    fun applySuggestion(id: String, findingId: String) = repo.applySuggestion(id, findingId)

    /**
     * 登记 AI 建议的处置：COPY 复制留痕、ADOPT 一键采用写回正文、UNDO 撤回到采纳前。
     * 联机时后端只记账，正文替换由前端写进本地状态（与后端 §3.3.5 的口径一致）。
     */
    fun recordAdoption(
        id: String, findingId: String, mode: String,
        paragraph: Int? = null, quote: String? = null, suggestion: String? = null
    ) {
        val api = server
        if (api == null) {
            repo.recordAdoption(id, findingId, mode)
            return
        }
        val article = state.value.article(id) ?: return
        runNetwork({
            val recorded = api.recordAdoption(article, findingId, mode, paragraph, quote, suggestion)
            // 后端只记账；正文替换由客户端写进本地状态，下一次保存 / 上传才真正落到后端版本。
            repo.recordAdoption(id, findingId, mode)
            repo.state.value.article(id)?.copy(adoptions = recorded.adoptions) ?: recorded
        }, repo::updateRemote)
    }

    fun setFindingIgnored(id: String, findingId: String, ignored: Boolean) =
        repo.setFindingIgnored(id, findingId, ignored)

    // ---------------------------------------------------------------- 导出

    /**
     * 导出签发版 .docx：正文 + 文末三审署名行 + 版本信息。
     * 写到应用专属外部目录 export/，通过 FileProvider 分享出去。
     */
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
        // 署名行以接口返回的 sign_line 为准（链长度动态）；离线时退回按 signers 拼。
        val signerLine = article.signedLine
        val meta = buildString {
            append("版本：第 ")
            append(article.versions.size)
            append(" 版")
            article.timeline.lastOrNull { it.action.name == "SIGN" }?.let {
                append("　签发时间：")
                append(com.newsreview.workbench.ui.formatTime(it.at))
            }
        }
        DocxWriter.write(target, article.title, article.paragraphs, signerLine, meta)
        repo.notify("已导出：${target.name}（已含三审署名行）")
        target
    }.getOrElse {
        repo.notify("导出失败：${it.message}")
        null
    }

    fun notify(message: String) = repo.notify(message)

    // ---------------------------------------------------------------- 只读

    fun reportOf(id: String) = repo.reportOf(id)
}
