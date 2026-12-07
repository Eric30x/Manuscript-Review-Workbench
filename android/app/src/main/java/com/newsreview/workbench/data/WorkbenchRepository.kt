package com.newsreview.workbench.data

import com.newsreview.workbench.domain.check.ArticleChecker
import com.newsreview.workbench.domain.check.CheckReport
import com.newsreview.workbench.domain.flow.ReviewFlow
import com.newsreview.workbench.domain.model.ActorAction
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleImage
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.ArticleTable
import com.newsreview.workbench.domain.model.ArticleVersion
import com.newsreview.workbench.domain.model.Adoption
import com.newsreview.workbench.domain.model.ChainMember
import com.newsreview.workbench.domain.model.CommentStatus
import com.newsreview.workbench.domain.model.Finding
import com.newsreview.workbench.domain.model.ReviewComment
import com.newsreview.workbench.domain.model.ReviewStep
import com.newsreview.workbench.domain.model.ReferenceMaterial
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.domain.model.TimelineEntry
import com.newsreview.workbench.domain.model.TranscriptCue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class WorkbenchState(
    val role: Role? = null,
    val articles: List<Article> = emptyList(),
    val materials: List<ReferenceMaterial> = DemoData.materials() + DemoData.realMaterials(),
    val transcript: List<TranscriptCue> = DemoData.transcript(),
    val notice: String? = null,
    val connected: Boolean = false,
    val busy: Boolean = false,
    /** 上传弹窗里的内联错误：上传失败时让原因留在弹窗上，而不是一闪而过的提示条。 */
    val uploadError: String? = null,
    /** AI 核验失败时的原因：失败态绝不显示「未发现疑点」，要能带重试。 */
    val checkError: String? = null,
    /** AI 报告页「跳到原句」的待处理跳转：回到详情页时消费，避免重建页面丢掉长文位置。 */
    val pendingJump: ParagraphJump? = null
) {
    val userName: String get() = role?.let { DemoData.roleNames[it] } ?: ""

    /** "我的待审"：轮到我这一级、还在审核中的稿件。 */
    val pendingForMe: List<Article>
        get() = role?.let { r ->
            articles.filter { it.status == ArticleStatus.IN_REVIEW && it.currentStep?.role == r }
        } ?: emptyList()

    /** "我的稿件"：写稿人视角是我提交的，审核人视角是我经手过的。演示里统一给全部。 */
    val myArticles: List<Article> get() = articles.sortedByDescending { it.updatedAt }

    fun article(id: String): Article? = articles.firstOrNull { it.id == id }
}

/** AI 报告页发起、详情页消费的一次「跳到原句」请求。 */
data class ParagraphJump(val articleId: String, val paragraph: Int)

/**
 * 演示用仓库：状态在内存里（StateFlow），进程存活期间全局共享。
 *
 * 说明：MVP 阶段不做持久化，重启应用会回到初始演示数据。
 * 下一步换成本地数据库（Room）即可，UI 层不用改。
 */
class WorkbenchRepository {

    companion object {
        /** 演示用单例：进程内共享同一份工作台状态。 */
        val shared: WorkbenchRepository by lazy { WorkbenchRepository() }
    }

    private val checker = ArticleChecker.default()
    private val _state = MutableStateFlow(WorkbenchState())
    private var demoBeforeServer: WorkbenchState? = null
    val state: StateFlow<WorkbenchState> = _state.asStateFlow()

    init {
        val seeded = DemoData.articles().map { checked(it) }
        _state.value = WorkbenchState(
            role = null,
            articles = seeded,
            materials = DemoData.materials() + DemoData.realMaterials(),
            transcript = DemoData.transcript()
        )
    }

    // ------------------------------------------------------------ 会话

    fun login(role: Role) = mutate { it.copy(role = role) }

    fun logout() = mutate { it.copy(role = null) }

    fun setBusy(busy: Boolean) = mutate { it.copy(busy = busy) }

    fun useServer(role: Role, articles: List<Article>) = mutate {
        demoBeforeServer = it.copy(role = null, busy = false, notice = null)
        WorkbenchState(role = role, articles = articles, materials = emptyList(),
            transcript = emptyList(), connected = true, busy = it.busy)
    }

    fun leaveServer() {
        demoBeforeServer?.let { _state.value = it }
        demoBeforeServer = null
    }

    fun refreshRemote(articles: List<Article>) = mutate { it.copy(articles = articles) }

    fun updateRemote(article: Article) = mutate { state ->
        state.copy(articles = state.articles.filterNot { it.id == article.id } + article)
    }

    fun notify(message: String) = mutate { it.copy(notice = message) }

    fun consumeNotice() = mutate { it.copy(notice = null) }

    fun setUploadError(message: String?) = mutate { it.copy(uploadError = message) }

    fun setCheckError(message: String?) = mutate { it.copy(checkError = message) }

    fun requestParagraphJump(articleId: String, paragraph: Int) =
        mutate { it.copy(pendingJump = ParagraphJump(articleId, paragraph)) }

    fun consumeParagraphJump() = mutate { it.copy(pendingJump = null) }

    // ------------------------------------------------------------ 查询

    fun reportOf(id: String): CheckReport? {
        val article = _state.value.article(id) ?: return null
        // 稿件上已带核验结果（服务端返回 / 内置真实样例）就直接用；没有才现算一遍本地词库。
        if (article.findings.isNotEmpty()) return CheckReport(article.findings, emptyList())
        return checkOf(article)
    }

    private fun checkOf(article: Article): CheckReport = checker.check(
        article = article,
        materials = _state.value.materials.filter { it.id in article.referenceIds },
        transcript = if (article.referenceIds.contains(DemoData.MATERIAL_TRANSCRIPT)) _state.value.transcript else emptyList()
    )

    /**
     * 跑一遍本地检查。已带核验结果的稿件默认保留原结果：服务端结论、内置真实样例都不能被
     * 本地词库悄悄覆盖；只有显式 recheck（force = true）才重算。
     */
    private fun checked(article: Article, force: Boolean = false): Article =
        if (!force && article.findings.isNotEmpty()) article
        else article.copy(findings = checkOf(article).findings)

    // ------------------------------------------------------------ 写稿人动作

    /** 导入 Word：新建一篇草稿并立即跑一遍 AI 预检。 */
    fun importFromDocx(
        title: String,
        paragraphs: List<String>,
        tables: List<ArticleTable> = emptyList(),
        images: List<ArticleImage> = emptyList()
    ): String {
        val id = "a-imported-${System.currentTimeMillis()}"
        val now = System.currentTimeMillis()
        val article = Article(
            id = id,
            title = title,
            pushText = "",
            paragraphs = paragraphs,
            // 导入时把 Word 里的表格与图片一起带进来，阅读页按原顺序还原。
            tables = tables,
            images = images,
            status = ArticleStatus.DRAFT,
            versions = listOf(ArticleVersion(1, now, writerName(), "由 Word 导入", paragraphs, submittedNo = null)),
            referenceIds = emptyList(),
            updatedAt = now
        )
        mutate { it.copy(articles = it.articles + checked(article)) }
        return id
    }

    /** 确认送审：草稿 / 已退回 → 审核中。下一位审稿人按 PG-08 选定（演示里回落到角色名）。 */
    fun submit(id: String, nextReviewer: String? = null) = updateArticle(id) { article ->
        val step = if (article.status == ArticleStatus.RETURNED) ReviewFlow.stepForResubmit(article) else ReviewStep.FIRST
        val action = if (article.status == ArticleStatus.RETURNED) ActorAction.RESUBMIT else ActorAction.SUBMIT
        // 送审成功才生成正式版号：当前正文那一版往前 +1，草稿在这一步转正。
        val submittedNo = (article.versions.mapNotNull { it.submittedNo }.maxOrNull() ?: 0) + 1
        val owner = ChainMember(0, "写稿人", Role.WRITER, writerName(), "OWNER")
        val node = ChainMember(
            level = 1,
            levelLabel = stepLabel(step),
            role = step.role,
            name = nextReviewer?.takeIf { it.isNotBlank() } ?: demoNameOf(step.role),
            status = "PENDING"
        )
        article.copy(
            owner = article.owner ?: Role.WRITER,
            status = ArticleStatus.IN_REVIEW,
            currentStep = step,
            passedSteps = if (action == ActorAction.RESUBMIT) article.passedSteps else emptySet(),
            chain = listOf(owner, node),
            handler = node,
            returnedAt = null,
            returnedBy = null,
            returnNote = null,
            versions = article.versions.map { version ->
                if (version.no == article.currentVersion?.no) version.copy(submittedNo = submittedNo) else version
            },
            timeline = article.timeline + TimelineEntry(
                at = System.currentTimeMillis(),
                actor = writerName(),
                role = Role.WRITER,
                action = action,
                step = step,
                note = if (action == ActorAction.RESUBMIT) "按退改意见修改后重新送审" else "提交送审"
            ),
            updatedAt = System.currentTimeMillis()
        )
    }

    /** 改稿：产出新版本（正文、标题、推送文案）。 */
    fun saveRevision(id: String, title: String, pushText: String, paragraphs: List<String>, note: String) =
        updateArticle(id) { article ->
            val nextNo = (article.versions.maxOfOrNull { it.no } ?: 0) + 1
            article.copy(
                title = title,
                pushText = pushText,
                paragraphs = paragraphs,
                versions = article.versions + ArticleVersion(
                    no = nextNo,
                    createdAt = System.currentTimeMillis(),
                    author = writerName(),
                    note = note,
                    paragraphs = paragraphs,
                    submittedNo = null
                ),
                updatedAt = System.currentTimeMillis()
            )
        }

    // ------------------------------------------------------------ 审核人动作

    fun passToNext(id: String, nextReviewer: String? = null) = updateArticle(id) { article ->
        val step = article.currentStep ?: ReviewStep.FIRST
        val (status, next) = ReviewFlow.afterPass(step)
        val advancedChain = advanceChain(article.chain, step.role, next, nextReviewer)
        article.copy(
            status = status,
            currentStep = next,
            passedSteps = article.passedSteps + step,
            chain = advancedChain,
            handler = advancedChain.firstOrNull { it.isPending },
            timeline = article.timeline + TimelineEntry(
                at = System.currentTimeMillis(),
                actor = reviewerName(),
                role = step.role,
                action = if (next == null) ActorAction.SIGN else ActorAction.PASS,
                step = step,
                note = if (next == null) "复核完毕，同意签发"
                else "送下一审 · " + (nextReviewer?.takeIf { it.isNotBlank() } ?: demoNameOf(next.role))
            ),
            updatedAt = System.currentTimeMillis()
        )
    }

    /** 确认签发：锁定版本 + 生成文末三审署名行（学校通知的硬要求）。 */
    fun sign(id: String) = updateArticle(id) { article ->
        val timeline = article.timeline + TimelineEntry(
            at = System.currentTimeMillis(),
            actor = reviewerName(),
            role = Role.FINAL,
            action = ActorAction.SIGN,
            step = ReviewStep.FINAL,
            note = "确认签发"
        )
        val signers = ReviewFlow.signersFrom(timeline)
        val signedParagraphs = signers?.let { ReviewFlow.appendSignerLine(article.paragraphs, it) }
            ?: article.paragraphs
        val nextNo = (article.versions.maxOfOrNull { it.no } ?: 0) + 1
        article.copy(
            status = ArticleStatus.SIGNED,
            currentStep = null,
            passedSteps = ReviewFlow.order.toSet(),
            signers = signers,
            signLineText = signers?.let { ReviewFlow.signerLine(it) },
            chain = article.chain.map {
                if (it.role == article.currentStep?.role) it.copy(status = "SIGNED") else it
            },
            handler = null,
            paragraphs = signedParagraphs,
            versions = article.versions + ArticleVersion(
                no = nextNo,
                createdAt = System.currentTimeMillis(),
                author = reviewerName(),
                note = "签发版（含三审署名行）",
                paragraphs = signedParagraphs,
                submittedNo = article.latestSubmittedVersionNo
            ),
            timeline = timeline,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun returnToWriter(id: String, note: String) = updateArticle(id) { article ->
        val step = article.currentStep ?: ReviewStep.FIRST
        article.copy(
            status = ArticleStatus.RETURNED,
            currentStep = step,
            returnedAt = step,
            returnedBy = reviewerName(),
            returnNote = note,
            chain = article.chain.map {
                if (it.role == step.role) it.copy(status = "RETURNED") else it
            },
            handler = null,
            timeline = article.timeline + TimelineEntry(
                at = System.currentTimeMillis(),
                actor = reviewerName(),
                role = step.role,
                action = ActorAction.RETURN,
                step = step,
                note = note
            ),
            updatedAt = System.currentTimeMillis()
        )
    }

    fun addComment(id: String, paragraphIndex: Int?, anchor: String?, text: String) =
        updateArticle(id) { article ->
            val comment = ReviewComment(
                id = "c-${System.currentTimeMillis()}",
                author = currentUserName(),
                authorRole = article.currentStep?.role ?: Role.WRITER,
                paragraphIndex = paragraphIndex,
                anchorText = anchor,
                text = text,
                createdAt = System.currentTimeMillis()
            )
            article.copy(comments = article.comments + comment, updatedAt = System.currentTimeMillis())
        }

    fun setCommentStatus(id: String, commentId: String, status: CommentStatus) =
        updateArticle(id) { article ->
            article.copy(
                comments = article.comments.map { if (it.id == commentId) it.copy(status = status) else it },
                updatedAt = System.currentTimeMillis()
            )
        }

    /** 一键采用 AI 建议。复用 recordAdoption，保证"采用"一定留痕、可撤销。 */
    fun applySuggestion(id: String, findingId: String) = recordAdoption(id, findingId, "ADOPT")

    fun setFindingIgnored(id: String, findingId: String, ignored: Boolean) =
        updateArticle(id) { article ->
            article.copy(
                findings = article.findings.map { if (it.id == findingId) it.copy(ignored = ignored) else it },
                updatedAt = System.currentTimeMillis()
            )
        }

    /**
     * 登记 AI 建议的处置（复制 / 一键采用 / 撤销）。采用时把建议写回正文并留一条可撤销对照；
     * 撤销时把正文改回去，并把这条采纳标记为已撤销（§3.3.5）。
     */
    fun recordAdoption(id: String, findingId: String, mode: String) = updateArticle(id) { article ->
        val finding = article.findings.firstOrNull { it.id == findingId } ?: return@updateArticle article
        val suggestion = finding.suggestions.firstOrNull().orEmpty()
        val now = System.currentTimeMillis()
        when (mode) {
            "COPY" -> article.copy(
                adoptions = article.adoptions +
                    Adoption(findingId, "COPY", currentUserName(), now, suggestion),
                updatedAt = now
            )

            "UNDO" -> {
                val target = article.activeAdoption(findingId) ?: return@updateArticle article
                article.copy(
                    paragraphs = replaceSuggestion(article.paragraphs, finding, target.suggestion, revert = true),
                    adoptions = article.adoptions.map { if (it === target) it.copy(undoneAt = now) else it },
                    findings = article.findings.map {
                        if (it.id == findingId) it.copy(resolved = false) else it
                    },
                    updatedAt = now
                )
            }

            else -> article.copy(
                paragraphs = replaceSuggestion(article.paragraphs, finding, suggestion, revert = false),
                findings = article.findings.map {
                    if (it.id == findingId) it.copy(resolved = true) else it
                },
                adoptions = article.adoptions +
                    Adoption(findingId, "ADOPT", currentUserName(), now, suggestion),
                updatedAt = now
            )
        }
    }

    /** 删除本人草稿（§5.1）。非草稿在这里也拦一道，避免演示态误删。 */
    fun deleteDraft(id: String) {
        val article = _state.value.article(id)
        if (article != null && article.status != ArticleStatus.DRAFT) {
            notify("这篇稿件已送审或已签发，不能删除")
            return
        }
        mutate { it.copy(articles = it.articles.filterNot { item -> item.id == id }) }
    }

    /** 重新跑一遍 AI 检查（改稿之后调用）。 */
    fun recheck(id: String) = updateArticle(id) { checked(it, force = true) }

    // ------------------------------------------------------------ 内部

    private fun currentUserName(): String =
        _state.value.role?.let { DemoData.roleNames[it] } ?: "演示用户"

    private fun writerName(): String = DemoData.roleNames.getValue(Role.WRITER)

    private fun reviewerName(): String = currentUserName()

    /** 级次文案与后端 workflow.LEVEL_LABELS 对齐（初审 / 复审 / 终审）。 */
    private fun stepLabel(step: ReviewStep): String = when (step) {
        ReviewStep.FIRST -> "初审"
        ReviewStep.SECOND -> "复审"
        ReviewStep.FINAL -> "终审"
    }

    private fun demoNameOf(role: Role): String = DemoData.roleNames[role] ?: role.label

    /**
     * 通过后更新链：当前环节标 DONE；有下一环节就把对应节点标 PENDING（先按角色复用已有节点，
     * 没有才追加，级次按入链顺序）。跟后端 `chain_members` 的口径一致。
     *
     * nextReviewer 是选人页选中的实名账号（AC-02）：带上就写进链上那一环，
     * 不带（例如离线脚本直接推进）才回落到该角色的默认演示名。
     */
    private fun advanceChain(
        chain: List<ChainMember>,
        doneRole: Role,
        next: ReviewStep?,
        nextReviewer: String? = null
    ): List<ChainMember> {
        val done = chain.map { if (it.role == doneRole && !it.isOwner) it.copy(status = "DONE") else it }
        if (next == null) return done
        val name = nextReviewer?.takeIf { it.isNotBlank() }
        if (done.any { it.role == next.role && !it.isOwner }) {
            return done.map {
                if (it.role == next.role && !it.isOwner) {
                    it.copy(status = "PENDING", name = name ?: it.name)
                } else {
                    it
                }
            }
        }
        val level = done.count { !it.isOwner } + 1
        return done + ChainMember(level, stepLabel(next), next.role, name ?: demoNameOf(next.role), "PENDING")
    }

    /** 把建议写回 / 撤回正文那一段。定位不到就原样返回，绝不改错位置。 */
    private fun replaceSuggestion(
        paragraphs: List<String>,
        finding: Finding,
        suggestion: String,
        revert: Boolean
    ): List<String> {
        val paragraph = paragraphs.getOrNull(finding.paragraphIndex) ?: return paragraphs
        val replaced = when {
            revert -> if (suggestion.isNotBlank() && paragraph.contains(suggestion)) {
                paragraph.replace(suggestion, finding.quote)
            } else {
                paragraph
            }
            finding.start >= 0 && finding.end > finding.start && finding.end <= paragraph.length ->
                paragraph.replaceRange(finding.start, finding.end, suggestion)
            else -> paragraph
        }
        if (replaced == paragraph) return paragraphs
        return paragraphs.toMutableList().also { it[finding.paragraphIndex] = replaced }
    }

    private fun updateArticle(id: String, transform: (Article) -> Article) = mutate { state ->
        state.copy(articles = state.articles.map { if (it.id == id) checked(transform(it)) else it })
    }

    private fun mutate(transform: (WorkbenchState) -> WorkbenchState) {
        _state.value = transform(_state.value)
    }
}
