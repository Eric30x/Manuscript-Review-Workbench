package com.newsreview.workbench.data

import com.newsreview.workbench.domain.check.ArticleChecker
import com.newsreview.workbench.domain.check.CheckReport
import com.newsreview.workbench.domain.diff.LocalDiff
import com.newsreview.workbench.domain.model.*
import com.newsreview.workbench.domain.rule.WordLists
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 稿件速建模板（写稿人零摩擦开篇）。 */
data class ArticleTemplate(
    val id: String,
    val name: String,
    val tag: String,
    val title: String,
    val paragraphs: List<String>
)

val BUILTIN_TEMPLATES: List<ArticleTemplate> = listOf(
    ArticleTemplate(
        id = "tpl-news",
        name = "校园新闻通稿",
        tag = "活动报道",
        title = "本校顺利举行……",
        paragraphs = listOf(
            "【导语】X月X日，本校在（地点）举行（活动名称）。来自（参与单位/群体）的XX名师生参加活动。",
            "【主体】活动现场，……（简要概括核心议程、关键数据与代表性亮点，注意区分报名人数与实到人数）。",
            "【引语】相关负责人在交流中表示：“……”（引用原话需保留限定条件，避免绝对化表述）。",
            "【结语】下一步，本校将继续推进……，为师生提供更优质的服务与平台。"
        )
    ),
    ArticleTemplate(
        id = "tpl-notice",
        name = "正式通知 / 公文",
        tag = "行政公文",
        title = "关于开展……的通知",
        paragraphs = listOf(
            "校属各单位：",
            "为切实做好……工作，结合本校实际，现就有关事项通知如下：",
            "一、工作时间与范围：X月X日至X月X日，覆盖……。",
            "二、重点任务与要求：各单位要认真自查，按时提交书面汇总材料。",
            "三、联系人与方式：请于X月X日17:00前报送至相关牵头部门。"
        )
    ),
    ArticleTemplate(
        id = "tpl-feature",
        name = "人物 / 成果专访",
        tag = "融媒特写",
        title = "深耕一线：记本校……团队",
        paragraphs = listOf(
            "近日，本校……团队在……领域取得阶段性进展，相关成果受到校内外广泛关注。",
            "回顾研发与实践历程，团队负责人介绍，从立项至今历时X个月，先后攻克了多项关键难题。",
            "“我们希望把每一项成果都落在真实需求上。”团队成员表示，未来将继续围绕……展开探索。"
        )
    )
)

data class WorkbenchState(
    val role: Role? = null,
    val accounts: List<AccountOption> = defaultAccounts(),
    val articles: List<Article> = emptyList(),
    val materials: List<ReferenceMaterial> = DemoData.materials() + DemoData.realMaterials(),
    val transcript: List<TranscriptCue> = DemoData.transcript(),
    val lexicon: List<LexiconEntry> = defaultLexiconEntries(),
    val lexiconCanEdit: Boolean = false,
    val lexiconLog: List<LexiconLogEntry> = emptyList(),
    val inbox: List<InboxItem> = emptyList(),
    val activeCheckJob: CheckJobStatus? = null,
    val notice: String? = null,
    val connected: Boolean = false,
    val serverUrl: String = "",
    val busy: Boolean = false,
    val uploadError: String? = null,
    val checkError: String? = null,
    val pendingJump: ParagraphJump? = null
) {
    val currentAccount: AccountOption?
        get() = role?.let { r -> accounts.firstOrNull { it.role == r } }

    val userName: String
        get() = currentAccount?.name ?: role?.displayName.orEmpty()

    val userTitle: String
        get() = currentAccount?.title ?: role?.label.orEmpty()

    /**
     * 精准按当前角色筛选“待我处理”：
     * - 写稿人：被退回待修改的稿件 + 尚未送审的草稿
     * - 审稿人：审核中且当前处理人正好轮到我的稿件
     */
    val pendingForMe: List<Article>
        get() {
            val r = role ?: return emptyList()
            return if (r == Role.WRITER) {
                articles.filter { it.status == ArticleStatus.RETURNED || it.status == ArticleStatus.DRAFT }
                    .sortedWith(compareBy<Article> { it.status != ArticleStatus.RETURNED }.thenByDescending { it.updatedAt })
            } else {
                articles.filter { it.status == ArticleStatus.IN_REVIEW && it.handlerRole == r }
                    .sortedByDescending { it.updatedAt }
            }
        }

    /** 我发起的（写稿人视角为全部本人稿件；审稿人视角为我参与过审批的稿件）。 */
    val mineOrParticipated: List<Article>
        get() {
            val r = role ?: return emptyList()
            return if (r == Role.WRITER) {
                articles.sortedByDescending { it.updatedAt }
            } else {
                articles.filter { a ->
                    a.handlerRole == r || a.chain.any { it.role == r } || a.timeline.any { it.role == r }
                }.sortedByDescending { it.updatedAt }
            }
        }

    val myArticles: List<Article> get() = articles.sortedByDescending { it.updatedAt }

    fun article(id: String): Article? = articles.firstOrNull { it.id == id }
}

data class ParagraphJump(val articleId: String, val paragraph: Int)

fun defaultAccounts(): List<AccountOption> = Role.entries.map {
    AccountOption(role = it, name = it.displayName, title = it.label, duty = it.duty, initial = it.initial)
}

fun defaultLexiconEntries(): List<LexiconEntry> {
    val list = mutableListOf<LexiconEntry>()
    var seq = 1
    fun add(rules: List<WordLists.WordRule>, category: String, level: String, directSwap: Boolean) {
        rules.forEach { rule ->
            list += LexiconEntry(
                id = "lex-${seq++}",
                word = rule.word,
                suggestion = rule.suggestion,
                replacement = if (directSwap) rule.suggestion else null,
                note = rule.note,
                category = category,
                level = level,
                enabled = true
            )
        }
    }
    add(WordLists.typo, "TYPO", "MEDIUM", directSwap = true)
    add(WordLists.banned, "SENSITIVE", "HIGH", directSwap = false)
    add(WordLists.style, "WORDING", "LOW", directSwap = false)
    add(WordLists.anonymize, "ANONYMIZE", "MEDIUM", directSwap = false)
    return list
}

/**
 * 统一工作台仓库：联网时以后端为权威数据源，离线演示态同样完整运行动态审稿链、规则扫描、词库 CRUD、Diff 与通知。
 */
class WorkbenchRepository {

    companion object {
        val shared: WorkbenchRepository by lazy { WorkbenchRepository() }
    }

    private val checker = ArticleChecker.default()
    private val _state = MutableStateFlow(WorkbenchState())
    private var demoBeforeServer: WorkbenchState? = null
    val state: StateFlow<WorkbenchState> = _state.asStateFlow()

    init {
        resetLocalDemo(keepRole = null)
    }

    fun resetLocalDemo(keepRole: Role? = _state.value.role) {
        val seeded = DemoData.articles().map { enrichLocal(checked(it)) }
        _state.value = WorkbenchState(
            role = keepRole,
            accounts = defaultAccounts(),
            articles = seeded,
            materials = DemoData.materials() + DemoData.realMaterials(),
            transcript = DemoData.transcript(),
            lexicon = defaultLexiconEntries(),
            lexiconCanEdit = keepRole != null && keepRole != Role.WRITER,
            lexiconLog = emptyList(),
            inbox = buildLocalInbox(seeded, keepRole)
        )
    }

    // ------------------------------------------------------------ 会话与角色

    fun login(role: Role) = mutate { s ->
        val updated = s.articles.map { enrichLocal(it, role) }
        s.copy(
            role = role,
            articles = updated,
            lexiconCanEdit = role != Role.WRITER,
            inbox = buildLocalInbox(updated, role)
        )
    }

    fun logout() = mutate { it.copy(role = null, activeCheckJob = null) }

    fun setBusy(busy: Boolean) = mutate { it.copy(busy = busy) }

    fun setActiveCheckJob(job: CheckJobStatus?) = mutate { it.copy(activeCheckJob = job) }

    fun useServer(
        role: Role,
        serverUrl: String,
        articles: List<Article>,
        accounts: List<AccountOption> = defaultAccounts(),
        inbox: List<InboxItem> = emptyList()
    ) = mutate { current ->
        if (!current.connected) {
            demoBeforeServer = current.copy(role = null, busy = false, notice = null, activeCheckJob = null)
        }
        WorkbenchState(
            role = role,
            accounts = accounts.ifEmpty { defaultAccounts() },
            articles = articles,
            materials = DemoData.materials() + DemoData.realMaterials(),
            transcript = DemoData.transcript(),
            lexicon = current.lexicon,
            lexiconCanEdit = role != Role.WRITER,
            lexiconLog = current.lexiconLog,
            inbox = inbox,
            connected = true,
            serverUrl = serverUrl,
            busy = current.busy
        )
    }

    fun leaveServer() {
        demoBeforeServer?.let { _state.value = it } ?: resetLocalDemo(keepRole = null)
        demoBeforeServer = null
    }

    fun refreshRemote(articles: List<Article>) = mutate { it.copy(articles = articles) }

    fun updateRemote(article: Article) = mutate { s ->
        val existing = s.articles.indexOfFirst { it.id == article.id }
        val next = if (existing >= 0) {
            s.articles.toMutableList().apply { set(existing, article) }
        } else {
            listOf(article) + s.articles
        }
        s.copy(articles = next)
    }

    fun removeArticle(id: String) = mutate { s ->
        s.copy(articles = s.articles.filterNot { it.id == id })
    }

    fun setInbox(items: List<InboxItem>) = mutate { it.copy(inbox = items) }

    fun setLexicon(entries: List<LexiconEntry>, canEdit: Boolean) =
        mutate { it.copy(lexicon = entries, lexiconCanEdit = canEdit) }

    fun setLexiconLog(log: List<LexiconLogEntry>) = mutate { it.copy(lexiconLog = log) }

    fun notify(message: String) = mutate { it.copy(notice = message) }
    fun consumeNotice() = mutate { it.copy(notice = null) }
    fun setUploadError(message: String?) = mutate { it.copy(uploadError = message) }
    fun setCheckError(message: String?) = mutate { it.copy(checkError = message) }
    fun requestParagraphJump(articleId: String, paragraph: Int) =
        mutate { it.copy(pendingJump = ParagraphJump(articleId, paragraph)) }
    fun consumeParagraphJump() = mutate { it.copy(pendingJump = null) }

    // ------------------------------------------------------------ 查询与检查

    fun reportOf(id: String): CheckReport? {
        val article = _state.value.article(id) ?: return null
        if (article.findings.isNotEmpty() || article.hasChecked) {
            return CheckReport(article.findings, emptyList())
        }
        return checkOf(article)
    }

    fun computeLocalDiff(id: String, fromVersion: Int, toVersion: Int): VersionDiff? {
        val article = _state.value.article(id) ?: return null
        val from = article.versions.firstOrNull { it.no == fromVersion } ?: return null
        val to = article.versions.firstOrNull { it.no == toVersion } ?: return null
        return LocalDiff.compare(from, to)
    }

    private fun checkOf(article: Article): CheckReport {
        val base = checker.check(
            article = article,
            materials = _state.value.materials.filter { it.id in article.referenceIds },
            transcript = if (article.referenceIds.contains(DemoData.MATERIAL_TRANSCRIPT)) _state.value.transcript else emptyList()
        )
        // 为离线规则命中补齐 directReplacement、risk、category 与 source
        val enriched = base.findings.map { f ->
            val cat = when (f.kind) {
                FindingKind.TYPO -> FindingCategory.TYPO
                FindingKind.BANNED_WORD -> FindingCategory.SENSITIVE
                FindingKind.STYLE -> FindingCategory.WORDING
                FindingKind.CONSISTENCY -> FindingCategory.COUNT
                FindingKind.FACT_SUPPORT -> FindingCategory.SUPPORT
                FindingKind.STRUCTURE -> FindingCategory.STRUCTURE
                else -> f.category
            }
            val risk = when (f.kind) {
                FindingKind.BANNED_WORD -> "HIGH"
                FindingKind.TYPO, FindingKind.CONSISTENCY -> "MEDIUM"
                else -> "LOW"
            }
            val rep = if (f.kind == FindingKind.TYPO || f.kind == FindingKind.STYLE) {
                f.suggestions.firstOrNull()?.takeIf { !it.startsWith("改") && !it.startsWith("删") && !it.startsWith("注明") }
            } else null
            f.copy(
                category = cat,
                risk = risk,
                source = "RULE",
                replacement = f.replacement ?: rep
            )
        }
        return CheckReport(enriched, base.agreements)
    }

    private fun checked(article: Article, force: Boolean = false): Article {
        if (!force && article.findings.isNotEmpty()) return article
        val report = checkOf(article)
        val round = (article.checkRound ?: 0) + 1
        val merged = if (force && article.findings.isNotEmpty()) {
            val seen = article.findings.map { Triple(it.paragraphIndex, it.quote, it.category) }.toSet()
            article.findings + report.findings.filter {
                Triple(it.paragraphIndex, it.quote, it.category) !in seen
            }.map { it.copy(round = round) }
        } else {
            report.findings.map { it.copy(round = round) }
        }
        return article.copy(
            findings = merged,
            checkRound = round,
            checkReady = true,
            serverChecked = true,
            checkSummary = buildSummary(merged, round)
        )
    }

    private fun buildSummary(findings: List<Finding>, round: Int): CheckSummary {
        val openList = findings.filter { it.isOpen }
        return CheckSummary(
            rounds = round,
            lastCheckedAt = System.currentTimeMillis(),
            total = findings.size,
            open = openList.size,
            high = openList.count { it.risk == "HIGH" },
            medium = openList.count { it.risk == "MEDIUM" },
            low = openList.count { it.risk == "LOW" },
            byCategory = openList.groupingBy { it.category.name }.eachCount(),
            stale = false,
            model = "本地规则引擎",
            degraded = false
        )
    }

    // ------------------------------------------------------------ 写稿人与审稿人本地动作

    fun importFromDocx(
        title: String,
        paragraphs: List<String>,
        tables: List<ArticleTable> = emptyList(),
        images: List<ArticleImage> = emptyList(),
        note: String = "新建稿件",
        runInitialCheck: Boolean = false
    ): String {
        val id = "a-local-${System.currentTimeMillis()}"
        val now = System.currentTimeMillis()
        val clean = paragraphs.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("") }
        val wc = clean.sumOf { p -> p.count { !it.isWhitespace() } }
        val raw = Article(
            id = id,
            title = title.ifBlank { "未命名稿件" },
            pushText = "",
            paragraphs = clean,
            tables = tables,
            images = images,
            status = ArticleStatus.DRAFT,
            owner = Role.WRITER,
            ownerName = Role.WRITER.displayName,
            versions = listOf(
                ArticleVersion(
                    no = 1,
                    createdAt = now,
                    author = Role.WRITER.displayName,
                    note = note,
                    paragraphs = clean,
                    submittedNo = null,
                    label = "草稿",
                    authorRole = Role.WRITER,
                    wordCount = wc,
                    excerpt = clean.firstOrNull().orEmpty().take(80)
                )
            ),
            updatedAt = now,
            wordCount = wc,
            excerpt = clean.firstOrNull().orEmpty().take(80)
        )
        val finalArticle = enrichLocal(if (runInitialCheck) checked(raw, force = true) else raw)
        mutate { s ->
            val next = listOf(finalArticle) + s.articles
            s.copy(articles = next, inbox = buildLocalInbox(next, s.role))
        }
        return id
    }

    fun recheckLocal(id: String) = updateArticle(id) { article ->
        checked(article, force = true)
    }

    /** 改稿（支持写稿人起草/退回修改，也支持审稿人在审核中直接微调并留痕）。 */
    fun saveRevision(id: String, title: String, pushText: String, paragraphs: List<String>, note: String) =
        updateArticle(id) { article ->
            val role = _state.value.role ?: Role.WRITER
            val actor = currentUserName()
            val now = System.currentTimeMillis()
            val nextNo = (article.versions.maxOfOrNull { it.no } ?: 0) + 1
            val wc = paragraphs.sumOf { p -> p.count { !it.isWhitespace() } }
            val label = if (role == Role.WRITER) "草稿" else "${actor}修订"
            val newVersion = ArticleVersion(
                no = nextNo,
                createdAt = now,
                author = actor,
                note = note.ifBlank { if (role == Role.WRITER) "修改稿件" else "审稿修订" },
                paragraphs = paragraphs,
                submittedNo = null,
                label = label,
                authorRole = role,
                sealed = false,
                wordCount = wc,
                excerpt = paragraphs.firstOrNull().orEmpty().take(80)
            )
            val newActivity = if (role != Role.WRITER) {
                article.activity + ActivityEntry(
                    action = "REVIEW_EDIT",
                    role = role,
                    actor = actor,
                    at = now,
                    version = nextNo,
                    note = note.ifBlank { "审稿中直接修订正文" }
                )
            } else article.activity
            val reAnchored = reAnchorFindings(article.findings, paragraphs)
            article.copy(
                title = title,
                pushText = pushText,
                paragraphs = paragraphs,
                versions = article.versions + newVersion,
                findings = reAnchored,
                checkSummary = article.checkSummary?.copy(stale = true),
                activity = newActivity,
                wordCount = wc,
                excerpt = paragraphs.firstOrNull().orEmpty().take(80),
                updatedAt = now
            )
        }

    /** 动态送审 / 重新送审：支持任意指定首位审稿人；退回重提默认回到退回人。 */
    fun submit(id: String, nextReviewer: String? = null) = updateArticle(id) { article ->
        val now = System.currentTimeMillis()
        val isResubmit = article.status == ArticleStatus.RETURNED
        val action = if (isResubmit) ActorAction.RESUBMIT else ActorAction.SUBMIT
        val targetRole = resolveReviewerRole(nextReviewer)
            ?: (if (isResubmit) article.returnedByRole else null)
            ?: Role.REVIEW_L1
        val targetName = nextReviewer?.takeIf { it.isNotBlank() } ?: targetRole.displayName
        val submittedNo = (article.versions.mapNotNull { it.submittedNo }.maxOrNull() ?: 0) + 1

        val ownerNode = ChainMember(0, "写稿人", Role.WRITER, Role.WRITER.displayName, "OWNER")
        val existingReviewers = article.chain.filterNot { it.isOwner }.toMutableList()
        val idx = existingReviewers.indexOfFirst { it.role == targetRole }
        val targetNode = if (idx >= 0) {
            existingReviewers[idx].copy(status = "PENDING", name = targetName).also { existingReviewers[idx] = it }
        } else {
            val lvl = existingReviewers.size + 1
            ChainMember(lvl, levelLabel(lvl), targetRole, targetName, "PENDING").also { existingReviewers += it }
        }
        val newChain = listOf(ownerNode) + existingReviewers

        article.copy(
            owner = article.owner ?: Role.WRITER,
            ownerName = Role.WRITER.displayName,
            status = ArticleStatus.IN_REVIEW,
            currentStep = stepOf(targetRole),
            chain = newChain,
            handler = targetNode,
            returnedAt = null,
            returnedBy = null,
            returnedByRole = null,
            returnNote = null,
            versions = article.versions.map { v ->
                if (v.no == article.currentVersion?.no) {
                    v.copy(submittedNo = submittedNo, label = "第 $submittedNo 版", sealed = true)
                } else v
            },
            timeline = article.timeline + TimelineEntry(
                at = now,
                actor = Role.WRITER.displayName,
                role = Role.WRITER,
                action = action,
                step = stepOf(targetRole),
                note = if (isResubmit) "修改后重新送审给 $targetName" else "提交送审给 $targetName",
                toName = targetName
            ),
            updatedAt = now
        )
    }

    /** 写稿人撤回送审（审稿人尚未处理前）。 */
    fun withdraw(id: String) = updateArticle(id) { article ->
        val now = System.currentTimeMillis()
        val lastSubmit = article.timeline.lastOrNull { it.action == ActorAction.SUBMIT || it.action == ActorAction.RESUBMIT }
        val backStatus = if (lastSubmit?.action == ActorAction.RESUBMIT) ArticleStatus.RETURNED else ArticleStatus.DRAFT
        val trimmedChain = article.chain.dropLastWhile { !it.isOwner && it.isPending }
        article.copy(
            status = backStatus,
            handler = null,
            currentStep = null,
            chain = trimmedChain,
            versions = article.versions.map { v ->
                if (v.no == article.currentVersion?.no) v.copy(submittedNo = null, label = "草稿", sealed = false) else v
            },
            activity = article.activity + ActivityEntry(
                action = "WITHDRAW",
                role = Role.WRITER,
                actor = Role.WRITER.displayName,
                at = now,
                version = article.latestVersionNo,
                note = "写稿人撤回送审"
            ),
            updatedAt = now
        )
    }

    /** 审稿人通过并动态转交任意下一位审稿人。 */
    fun passToNext(id: String, nextReviewer: String? = null) = updateArticle(id) { article ->
        val now = System.currentTimeMillis()
        val actorRole = _state.value.role ?: article.handlerRole ?: Role.REVIEW_L1
        val actorName = actorRole.displayName
        val nextRole = resolveReviewerRole(nextReviewer) ?: when (actorRole) {
            Role.REVIEW_L1 -> Role.REVIEW_L2
            Role.REVIEW_L2 -> Role.FINAL
            else -> Role.FINAL
        }
        val nextName = nextReviewer?.takeIf { it.isNotBlank() } ?: nextRole.displayName

        val updatedChain = article.chain.map { node ->
            if (!node.isOwner && node.role == actorRole) node.copy(status = "DONE") else node
        }.toMutableList()
        val existingIdx = updatedChain.indexOfFirst { !it.isOwner && it.role == nextRole }
        val nextNode = if (existingIdx >= 0) {
            updatedChain[existingIdx].copy(status = "PENDING", name = nextName).also { updatedChain[existingIdx] = it }
        } else {
            val lvl = updatedChain.count { !it.isOwner } + 1
            ChainMember(lvl, levelLabel(lvl), nextRole, nextName, "PENDING").also { updatedChain += it }
        }

        article.copy(
            status = ArticleStatus.IN_REVIEW,
            currentStep = stepOf(nextRole),
            chain = updatedChain,
            handler = nextNode,
            timeline = article.timeline + TimelineEntry(
                at = now,
                actor = actorName,
                role = actorRole,
                action = ActorAction.PASS,
                step = stepOf(actorRole),
                note = "通过并转交 $nextName",
                toName = nextName
            ),
            updatedAt = now
        )
    }

    /** 签发权下放：链上任意当前审稿人均可直接终审签发，动态生成署名行。 */
    fun sign(id: String) = updateArticle(id) { article ->
        val now = System.currentTimeMillis()
        val actorRole = _state.value.role?.takeIf { it.isReviewer } ?: article.handlerRole ?: Role.FINAL
        val actorName = actorRole.displayName

        val reviewers = article.chain.filterNot { it.isOwner }.toMutableList()
        val idx = reviewers.indexOfFirst { it.role == actorRole }
        if (idx >= 0) {
            reviewers[idx] = reviewers[idx].copy(status = "SIGNED")
        } else {
            val lvl = reviewers.size + 1
            reviewers += ChainMember(lvl, levelLabel(lvl), actorRole, actorName, "SIGNED")
        }
        val newChain = listOf(ChainMember(0, "写稿人", Role.WRITER, Role.WRITER.displayName, "OWNER")) + reviewers
        val dynamicSignLine = reviewers.joinToString("　") { "${it.levelLabel}：${it.name}" }
        val nextNo = (article.versions.maxOfOrNull { it.no } ?: 0) + 1
        article.copy(
            status = ArticleStatus.SIGNED,
            currentStep = null,
            handler = null,
            chain = newChain,
            signLineText = dynamicSignLine,
            versions = article.versions + ArticleVersion(
                no = nextNo,
                createdAt = now,
                author = actorName,
                note = "终审签发（$dynamicSignLine）",
                paragraphs = article.paragraphs,
                submittedNo = article.latestSubmittedVersionNo ?: 1,
                label = "签发定稿",
                authorRole = actorRole,
                sealed = true,
                wordCount = article.displayWordCount,
                excerpt = article.displayExcerpt
            ),
            timeline = article.timeline + TimelineEntry(
                at = now,
                actor = actorName,
                role = actorRole,
                action = ActorAction.SIGN,
                step = stepOf(actorRole),
                note = "确认终审签发"
            ),
            updatedAt = now
        )
    }

    fun returnToWriter(id: String, note: String, paragraph: Int? = null, quote: String? = null) =
        updateArticle(id) { article ->
            val now = System.currentTimeMillis()
            val actorRole = _state.value.role?.takeIf { it.isReviewer } ?: article.handlerRole ?: Role.REVIEW_L1
            val actorName = actorRole.displayName
            val comment = ReviewComment(
                id = "c-$now",
                author = actorName,
                authorRole = actorRole,
                paragraphIndex = paragraph,
                anchorText = quote,
                text = note,
                createdAt = now,
                sourceVersion = article.latestVersionNo
            )
            article.copy(
                status = ArticleStatus.RETURNED,
                currentStep = stepOf(actorRole),
                returnedAt = stepOf(actorRole),
                returnedBy = actorName,
                returnedByRole = actorRole,
                returnNote = note,
                handler = null,
                chain = article.chain.map { if (!it.isOwner && it.role == actorRole) it.copy(status = "RETURNED") else it },
                comments = article.comments + comment,
                timeline = article.timeline + TimelineEntry(
                    at = now,
                    actor = actorName,
                    role = actorRole,
                    action = ActorAction.RETURN,
                    step = stepOf(actorRole),
                    note = note
                ),
                updatedAt = now
            )
        }

    fun addComment(id: String, paragraphIndex: Int?, anchor: String?, text: String) =
        updateArticle(id) { article ->
            val now = System.currentTimeMillis()
            val actorRole = _state.value.role ?: Role.REVIEW_L1
            val comment = ReviewComment(
                id = "c-$now",
                author = actorRole.displayName,
                authorRole = actorRole,
                paragraphIndex = paragraphIndex,
                anchorText = anchor,
                text = text,
                createdAt = now,
                sourceVersion = article.latestVersionNo
            )
            article.copy(
                comments = article.comments + comment,
                timeline = article.timeline + TimelineEntry(
                    at = now,
                    actor = actorRole.displayName,
                    role = actorRole,
                    action = ActorAction.COMMENT,
                    step = stepOf(actorRole),
                    note = text
                ),
                updatedAt = now
            )
        }

    fun setCommentStatus(id: String, commentId: String, status: CommentStatus) =
        updateArticle(id) { article ->
            article.copy(
                comments = article.comments.map { if (it.id == commentId) it.copy(status = status) else it },
                updatedAt = System.currentTimeMillis()
            )
        }

    fun setIssueDispositionLocal(id: String, issueId: String, state: String, note: String = "") =
        updateArticle(id) { article ->
            val now = System.currentTimeMillis()
            val actor = currentUserName()
            val role = _state.value.role
            val disp = if (state == "OPEN") null else IssueDisposition(state, actor, role?.name, now, note)
            val updatedFindings = article.findings.map { f ->
                if (f.id == issueId) f.copy(
                    disposition = disp,
                    resolved = state == "FIXED",
                    ignored = state == "IGNORED"
                ) else f
            }
            article.copy(
                findings = updatedFindings,
                checkSummary = buildSummary(updatedFindings, article.checkRound ?: 1),
                activity = article.activity + ActivityEntry(
                    action = "ISSUE_MARK",
                    role = role,
                    actor = actor,
                    at = now,
                    version = article.latestVersionNo,
                    note = "${disp?.label ?: "恢复待处理"}"
                ),
                updatedAt = now
            )
        }

    fun applySuggestion(id: String, findingId: String) = recordAdoption(id, findingId, "ADOPT")

    fun setFindingIgnored(id: String, findingId: String, ignored: Boolean) =
        setIssueDispositionLocal(id, findingId, if (ignored) "IGNORED" else "OPEN")

    fun recordAdoption(
        id: String,
        findingId: String,
        mode: String,
        replacementOverride: String? = null
    ) = updateArticle(id) { article ->
        val finding = article.findings.firstOrNull { it.id == findingId } ?: return@updateArticle article
        val rep = replacementOverride ?: finding.directReplacement ?: finding.suggestions.firstOrNull().orEmpty()
        val now = System.currentTimeMillis()
        val actor = currentUserName()
        when (mode) {
            "COPY" -> article.copy(
                adoptions = article.adoptions + Adoption(findingId, "COPY", actor, now, rep),
                updatedAt = now
            )
            "UNDO" -> {
                val target = article.activeAdoption(findingId) ?: return@updateArticle article
                val swap = target.replacement ?: target.suggestion
                val reverted = replaceOnce(article.paragraphs, finding.paragraphIndex, swap, finding.quote)
                val updatedFindings = reAnchorFindings(
                    article.findings.map { if (it.id == findingId) it.copy(resolved = false, disposition = null) else it },
                    reverted
                )
                article.copy(
                    paragraphs = reverted,
                    adoptions = article.adoptions.map { if (it === target) it.copy(undoneAt = now) else it },
                    findings = updatedFindings,
                    checkSummary = buildSummary(updatedFindings, article.checkRound ?: 1),
                    updatedAt = now
                )
            }
            else -> {
                val appliedParagraphs = if (rep.isNotEmpty() || replacementOverride != null) {
                    replaceOnce(article.paragraphs, finding.paragraphIndex, finding.quote, rep)
                } else article.paragraphs
                val disp = IssueDisposition("FIXED", actor, _state.value.role?.name, now)
                val updatedFindings = reAnchorFindings(
                    article.findings.map { if (it.id == findingId) it.copy(resolved = true, disposition = disp) else it },
                    appliedParagraphs
                )
                article.copy(
                    paragraphs = appliedParagraphs,
                    findings = updatedFindings,
                    checkSummary = buildSummary(updatedFindings, article.checkRound ?: 1),
                    adoptions = article.adoptions + Adoption(
                        issueId = findingId,
                        mode = "ADOPT",
                        actor = actor,
                        at = now,
                        suggestion = finding.suggestions.firstOrNull() ?: rep,
                        replacement = rep,
                        applied = appliedParagraphs != article.paragraphs
                    ),
                    updatedAt = now
                )
            }
        }
    }

    fun deleteDraft(id: String) {
        val article = _state.value.article(id)
        if (article != null && article.status != ArticleStatus.DRAFT) {
            notify("这篇稿件已送审或已签发，不能删除")
            return
        }
        mutate { s ->
            val next = s.articles.filterNot { it.id == id }
            s.copy(articles = next, inbox = buildLocalInbox(next, s.role))
        }
    }

    // ------------------------------------------------------------ 离线词库 CRUD

    fun addLexiconLocal(
        word: String,
        suggestion: String,
        replacement: String?,
        note: String,
        category: String,
        level: String
    ) {
        if (_state.value.role == Role.WRITER) {
            notify("词库由审稿人维护")
            return
        }
        val cleanWord = word.trim()
        if (_state.value.lexicon.any { it.word == cleanWord && it.category == category }) {
            notify("词条「$cleanWord」已存在")
            return
        }
        val entry = LexiconEntry(
            id = "lex-${System.currentTimeMillis()}",
            word = cleanWord,
            suggestion = suggestion.trim(),
            replacement = replacement?.trim()?.takeIf { it.isNotEmpty() },
            note = note.trim(),
            category = category,
            level = level,
            enabled = true
        )
        val logItem = LexiconLogEntry(
            at = System.currentTimeMillis(),
            actor = currentUserName(),
            role = _state.value.role?.name ?: "",
            op = "ADD",
            word = cleanWord,
            after = "${entry.word} → ${entry.suggestion}"
        )
        mutate { it.copy(lexicon = listOf(entry) + it.lexicon, lexiconLog = listOf(logItem) + it.lexiconLog) }
    }

    fun deleteLexiconLocal(entryId: String) {
        if (_state.value.role == Role.WRITER) {
            notify("词库由审稿人维护")
            return
        }
        val target = _state.value.lexicon.firstOrNull { it.id == entryId } ?: return
        val logItem = LexiconLogEntry(
            at = System.currentTimeMillis(),
            actor = currentUserName(),
            role = _state.value.role?.name ?: "",
            op = "DELETE",
            word = target.word,
            before = "${target.word} → ${target.suggestion}"
        )
        mutate {
            it.copy(
                lexicon = it.lexicon.filterNot { e -> e.id == entryId },
                lexiconLog = listOf(logItem) + it.lexiconLog
            )
        }
    }

    // ------------------------------------------------------------ 内部工具

    private fun currentUserName(): String =
        _state.value.currentAccount?.name ?: _state.value.role?.displayName ?: "林小舟"

    private fun resolveReviewerRole(nameOrRole: String?): Role? {
        val raw = nameOrRole?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return Role.entries.firstOrNull {
            it.isReviewer && (it.displayName == raw || it.label == raw || it.name.equals(raw, ignoreCase = true))
        }
    }

    private fun stepOf(role: Role): ReviewStep = when (role) {
        Role.REVIEW_L1 -> ReviewStep.FIRST
        Role.REVIEW_L2 -> ReviewStep.SECOND
        else -> ReviewStep.FINAL
    }

    private fun levelLabel(level: Int): String = when (level) {
        1 -> "初审"
        2 -> "复审"
        3 -> "终审"
        else -> "第${level}审"
    }

    private fun replaceOnce(paragraphs: List<String>, preferIndex: Int, target: String, replacement: String): List<String> {
        if (target.isEmpty()) return paragraphs
        val preferred = paragraphs.getOrNull(preferIndex)
        if (preferred != null && preferred.contains(target)) {
            return paragraphs.toMutableList().also { it[preferIndex] = preferred.replaceFirst(target, replacement) }
        }
        val found = paragraphs.indexOfFirst { it.contains(target) }
        if (found >= 0) {
            return paragraphs.toMutableList().also { it[found] = paragraphs[found].replaceFirst(target, replacement) }
        }
        return paragraphs
    }

    private fun reAnchorFindings(findings: List<Finding>, paragraphs: List<String>): List<Finding> =
        findings.map { f ->
            val same = paragraphs.getOrNull(f.paragraphIndex)?.indexOf(f.quote) ?: -1
            if (same >= 0) {
                f.copy(start = same, end = same + f.quote.length, anchorState = "OK")
            } else {
                val movedIdx = paragraphs.indexOfFirst { it.contains(f.quote) }
                if (movedIdx >= 0) {
                    val pos = paragraphs[movedIdx].indexOf(f.quote)
                    f.copy(paragraphIndex = movedIdx, start = pos, end = pos + f.quote.length, anchorState = "MOVED")
                } else {
                    f.copy(start = -1, end = -1, anchorState = "LOST")
                }
            }
        }

    /** 计算离线模式下的权限标志（与后端 workflow.allowed_actions / can_edit 对齐）。 */
    private fun enrichLocal(article: Article, roleOverride: Role? = _state.value.role): Article {
        val role = roleOverride ?: Role.WRITER
        val owner = article.owner ?: Role.WRITER
        val canEdit = when {
            role == owner && (article.status == ArticleStatus.DRAFT || article.status == ArticleStatus.RETURNED) -> true
            article.status == ArticleStatus.IN_REVIEW && article.handlerRole == role -> true
            else -> false
        }
        val editMode = if (!canEdit) null else if (role == owner) "OWNER" else "REVIEWER"
        val allowed = buildSet {
            if (role == owner && article.status == ArticleStatus.DRAFT) {
                add("SUBMIT")
                add("DELETE")
            }
            if (role == owner && article.status == ArticleStatus.RETURNED) {
                add("RESUBMIT")
            }
            if (role == owner && article.status == ArticleStatus.IN_REVIEW) {
                val lastSubIdx = article.timeline.indexOfLast {
                    it.action == ActorAction.SUBMIT || it.action == ActorAction.RESUBMIT
                }
                val afterSub = if (lastSubIdx >= 0) article.timeline.drop(lastSubIdx + 1) else emptyList()
                val untouched = afterSub.none {
                    it.action == ActorAction.PASS || it.action == ActorAction.COMMENT || it.action == ActorAction.RETURN
                } && article.activity.none { it.action == "REVIEW_EDIT" }
                if (untouched) add("WITHDRAW")
            }
            if (article.status == ArticleStatus.IN_REVIEW && article.handlerRole == role) {
                add("COMMENT")
                add("RETURN")
                add("PASS")
                add("SIGN")
            }
        }
        return article.copy(
            owner = owner,
            ownerName = owner.displayName,
            canEdit = canEdit,
            editMode = editMode,
            canDelete = "DELETE" in allowed,
            allowedActions = allowed,
            checkReady = article.hasChecked || article.findings.isNotEmpty(),
            checkSummary = article.checkSummary ?: if (article.findings.isNotEmpty()) {
                buildSummary(article.findings, article.checkRound ?: 1)
            } else null
        )
    }

    private fun buildLocalInbox(articles: List<Article>, role: Role?): List<InboxItem> {
        if (role == null) return emptyList()
        val items = mutableListOf<InboxItem>()
        articles.forEach { a ->
            if (a.status == ArticleStatus.IN_REVIEW && a.handlerRole == role) {
                val last = a.timeline.lastOrNull()
                items += InboxItem(
                    id = "${a.id}-assigned-${a.updatedAt}",
                    kind = "ASSIGNED",
                    articleId = a.id,
                    title = a.title,
                    actor = last?.actor ?: Role.WRITER.displayName,
                    at = last?.at ?: a.updatedAt,
                    note = last?.note ?: "等待你审核把关"
                )
            }
            if (role == Role.WRITER && a.status == ArticleStatus.RETURNED) {
                items += InboxItem(
                    id = "${a.id}-returned-${a.updatedAt}",
                    kind = "RETURNED",
                    articleId = a.id,
                    title = a.title,
                    actor = a.returnedBy ?: "审稿人",
                    at = a.updatedAt,
                    note = a.returnNote ?: "请按意见修改后重新送审"
                )
            }
            if (a.status == ArticleStatus.SIGNED && (role == Role.WRITER || a.chain.any { it.role == role })) {
                val signEv = a.timeline.lastOrNull { it.action == ActorAction.SIGN }
                if (signEv != null && signEv.role != role) {
                    items += InboxItem(
                        id = "${a.id}-signed-${signEv.at}",
                        kind = "SIGNED",
                        articleId = a.id,
                        title = a.title,
                        actor = signEv.actor,
                        at = signEv.at,
                        note = a.signedLine ?: "已完成终审签发"
                    )
                }
            }
        }
        return items.sortedByDescending { it.at }.take(40)
    }

    private fun updateArticle(id: String, transform: (Article) -> Article) = mutate { s ->
        val next = s.articles.map { if (it.id == id) enrichLocal(transform(it), s.role) else it }
        s.copy(articles = next, inbox = buildLocalInbox(next, s.role))
    }

    private fun mutate(transform: (WorkbenchState) -> WorkbenchState) {
        _state.value = transform(_state.value)
    }
}
