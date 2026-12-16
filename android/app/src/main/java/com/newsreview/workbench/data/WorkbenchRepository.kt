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

/** 可切换的体验身份（覆盖内置 4 角色 + 团队通讯录新增/创建的任意成员）。 */
data class SwitchableIdentity(
    val id: String,
    val role: Role,
    val name: String,
    val account: String,
    val department: String,
    val title: String,
    val duty: String,
    val initial: String,
    val teamMember: TeamMember? = null
)

data class WorkbenchState(
    val role: Role? = null,
    val activeMember: TeamMember? = null,
    val accounts: List<AccountOption> = defaultAccounts(),
    val teamMembers: List<TeamMember> = TeamContactService.defaultTeamMembers(),
    val articles: List<Article> = emptyList(),
    val materials: List<ReferenceMaterial> = DemoData.materials() + DemoData.realMaterials(),
    val transcript: List<TranscriptCue> = DemoData.transcript(),
    val lexicon: List<LexiconEntry> = defaultLexiconEntries(),
    val lexiconCanEdit: Boolean = false,
    val lexiconFeedbackCount: Int = 0,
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
        get() = activeMember?.name?.takeIf { it.isNotBlank() }
            ?: currentAccount?.name
            ?: role?.displayName.orEmpty()

    val userTitle: String
        get() = activeMember?.title?.takeIf { it.isNotBlank() }
            ?: currentAccount?.title
            ?: role?.label.orEmpty()

    val userAccount: String
        get() = activeMember?.account?.takeIf { it.isNotBlank() }
            ?: currentAccount?.account?.takeIf { it.isNotBlank() }
            ?: defaultAccountHandle(role)

    val userDepartment: String
        get() = activeMember?.department?.takeIf { it.isNotBlank() }
            ?: currentAccount?.department?.takeIf { it.isNotBlank() }
            ?: defaultDepartment(role)

    val userDuty: String
        get() = activeMember?.deptAndTitle?.takeIf { it.isNotBlank() }
            ?: currentAccount?.duty
            ?: role?.duty.orEmpty()

    val currentMemberId: String? get() = activeMember?.id ?: role?.name

    fun isCurrentUser(name: String, account: String? = null): Boolean {
        val myAcc = userAccount.trim()
        if (!account.isNullOrBlank() && myAcc.isNotEmpty()) {
            return account.trim().equals(myAcc, ignoreCase = true)
        }
        val myName = userName.trim()
        return myName.isNotEmpty() && name.trim() == myName
    }

    /** 判断某篇审核中稿件当前是否正好指派给当前登录身份（优先按实名精准匹配，支持新增成员独立收待办）。 */
    fun isHandledByMe(article: Article): Boolean {
        val r = role ?: return false
        if (article.status != ArticleStatus.IN_REVIEW) return false
        if (connected) {
            article.handler?.memberId?.let { return it == currentMemberId }
        }
        val hName = article.handlerName?.trim()
        val myName = userName.trim()
        if (!hName.isNullOrBlank() && myName.isNotBlank()) {
            return hName == myName
        }
        return article.handlerRole == r
    }

    /**
     * 精准按当前身份筛选“待我处理”：
     * - 写稿人：被退回待修改的稿件 + 尚未送审的草稿（以及若被指派审稿则一并展示）
     * - 审稿人（含通讯录新增/新建成员）：审核中且当前处理人正好轮到本人的稿件
     */
    val pendingForMe: List<Article>
        get() {
            val r = role ?: return emptyList()
            val myName = userName.trim()
            val isWriterPerspective = r == Role.WRITER && (activeMember == null || activeMember.role == Role.WRITER)
            return if (isWriterPerspective) {
                articles.filter {
                    val ownedByMe = activeMember == null || it.ownerName.isNullOrBlank() || it.ownerName == myName
                    (ownedByMe && (it.status == ArticleStatus.RETURNED || it.status == ArticleStatus.DRAFT)) ||
                        isHandledByMe(it)
                }.sortedWith(compareBy<Article> { it.status != ArticleStatus.RETURNED }.thenByDescending { it.updatedAt })
            } else {
                articles.filter { isHandledByMe(it) }
                    .sortedByDescending { it.updatedAt }
            }
        }

    /** 我发起的（写稿人视角为全部本人稿件；审稿人视角为我参与过审批的稿件）。 */
    val mineOrParticipated: List<Article>
        get() {
            val r = role ?: return emptyList()
            val myName = userName.trim()
            return if (r == Role.WRITER && activeMember == null) {
                articles.sortedByDescending { it.updatedAt }
            } else {
                articles.filter { a ->
                    isHandledByMe(a) ||
                        a.chain.any { it.name == myName || (activeMember == null && it.role == r) } ||
                        a.timeline.any { it.actor == myName || (activeMember == null && it.role == r) }
                }.sortedByDescending { it.updatedAt }
            }
        }

    /** 全部可切换体验身份：4 个内置演示账号 + 团队通讯录中新增/新建成员（便于完整演示 A 送审给 B -> 切到 B 看待办）。 */
    val switchableIdentities: List<SwitchableIdentity>
        get() {
            val base = accounts.map { acc ->
                val accHandle = acc.account.ifBlank { defaultAccountHandle(acc.role) }
                val dept = acc.department.ifBlank { defaultDepartment(acc.role) }
                SwitchableIdentity(
                    id = "builtin-${acc.role.name}",
                    role = acc.role,
                    name = acc.name,
                    account = accHandle,
                    department = dept,
                    title = acc.title,
                    duty = acc.duty,
                    initial = acc.initial,
                    teamMember = null
                )
            }
            if (connected) return if (activeMember == null) base else emptyList()
            val seenNames = base.map { it.name.trim() }.toMutableSet()
            val seenAccounts = base.map { it.account.trim().lowercase() }.toMutableSet()
            val extras = teamMembers.mapNotNull { m ->
                val nameKey = m.name.trim()
                val accKey = m.account.trim().lowercase()
                if (nameKey in seenNames || (accKey.isNotEmpty() && accKey in seenAccounts)) {
                    return@mapNotNull null
                }
                seenNames += nameKey
                if (accKey.isNotEmpty()) seenAccounts += accKey
                SwitchableIdentity(
                    id = m.id,
                    role = m.role,
                    name = m.name,
                    account = m.account,
                    department = m.department,
                    title = m.title,
                    duty = m.deptAndTitle.ifBlank { m.role.duty },
                    initial = m.initial,
                    teamMember = m
                )
            }
            return base + extras
        }

    fun pendingCountFor(identity: SwitchableIdentity): Int {
        val isWriter = identity.role == Role.WRITER && identity.teamMember == null
        return if (isWriter) {
            articles.count {
                it.status == ArticleStatus.RETURNED ||
                    it.status == ArticleStatus.DRAFT ||
                    (it.status == ArticleStatus.IN_REVIEW && it.handlerName == identity.name)
            }
        } else {
            articles.count { a ->
                a.status == ArticleStatus.IN_REVIEW &&
                    (if (!a.handlerName.isNullOrBlank()) a.handlerName == identity.name else a.handlerRole == identity.role)
            }
        }
    }

    val myArticles: List<Article> get() = articles.sortedByDescending { it.updatedAt }

    fun article(id: String): Article? = articles.firstOrNull { it.id == id }
}

data class ParagraphJump(val articleId: String, val paragraph: Int)

fun defaultAccountHandle(role: Role?): String = when (role) {
    Role.WRITER -> "linxiaozhou"
    Role.REVIEW_L1 -> "shenjia"
    Role.REVIEW_L2 -> "guyan"
    Role.FINAL -> "zhengyi"
    null -> ""
}

fun defaultDepartment(role: Role?): String = when (role) {
    Role.WRITER -> "融媒体中心"
    Role.REVIEW_L1 -> "融媒体中心"
    Role.REVIEW_L2 -> "本校宣传部"
    Role.FINAL -> "本校宣传部"
    null -> ""
}

fun defaultAccounts(): List<AccountOption> = Role.entries.map {
    AccountOption(
        role = it,
        name = it.displayName,
        title = it.label,
        duty = it.duty,
        initial = it.initial,
        account = defaultAccountHandle(it),
        department = defaultDepartment(it)
    )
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

    private data class LocalFeedbackRecord(
        val articleId: String,
        val action: String,
        val quote: String,
        val replacement: String,
        val category: String,
        val actorRole: Role?
    )

    private val checker = ArticleChecker.default()
    private val _state = MutableStateFlow(WorkbenchState())
    private val localFeedback = mutableListOf<LocalFeedbackRecord>()
    private var demoBeforeServer: WorkbenchState? = null
    val state: StateFlow<WorkbenchState> = _state.asStateFlow()

    init {
        resetLocalDemo(keepRole = null)
    }

    fun resetLocalDemo(keepRole: Role? = _state.value.role) {
        localFeedback.clear()
        val currentTeam = _state.value.teamMembers
        val currentMember = if (keepRole != null) _state.value.activeMember else null
        val actorName = currentMember?.name ?: keepRole?.displayName
        val seeded = DemoData.articles().map { enrichLocal(checked(it), keepRole, actorName) }
        _state.value = WorkbenchState(
            role = keepRole,
            activeMember = currentMember,
            accounts = defaultAccounts(),
            teamMembers = currentTeam,
            articles = seeded,
            materials = DemoData.materials() + DemoData.realMaterials(),
            transcript = DemoData.transcript(),
            lexicon = defaultLexiconEntries(),
            lexiconCanEdit = keepRole != null && keepRole != Role.WRITER,
            lexiconFeedbackCount = 0,
            lexiconLog = emptyList(),
            inbox = buildLocalInbox(seeded, keepRole, actorName)
        )
    }

    // ------------------------------------------------------------ 团队通讯录单一事实源同步

    fun setTeamMembers(members: List<TeamMember>) = mutate { s ->
        s.copy(teamMembers = members)
    }

    // ------------------------------------------------------------ 会话与角色

    fun login(role: Role) = mutate { s ->
        val actorName = s.accounts.firstOrNull { it.role == role }?.name ?: role.displayName
        val updated = s.articles.map { enrichLocal(it, role, actorName) }
        s.copy(
            role = role,
            activeMember = null,
            articles = updated,
            lexiconCanEdit = role != Role.WRITER,
            inbox = buildLocalInbox(updated, role, actorName)
        )
    }

    fun switchToMember(member: TeamMember) = mutate { s ->
        val updated = s.articles.map { enrichLocal(it, member.role, member.name) }
        s.copy(
            role = member.role,
            activeMember = member,
            articles = updated,
            lexiconCanEdit = member.role != Role.WRITER,
            inbox = buildLocalInbox(updated, member.role, member.name)
        )
    }

    fun logout() = mutate { it.copy(role = null, activeMember = null, activeCheckJob = null) }

    fun setBusy(busy: Boolean) = mutate { it.copy(busy = busy) }

    fun setActiveCheckJob(job: CheckJobStatus?) = mutate { it.copy(activeCheckJob = job) }

    fun useServer(
        role: Role,
        serverUrl: String,
        articles: List<Article>,
        accounts: List<AccountOption> = defaultAccounts(),
        inbox: List<InboxItem> = emptyList(),
        members: List<TeamMember> = emptyList(),
        activeMember: TeamMember? = null
    ) = mutate { current ->
        if (!current.connected) {
            demoBeforeServer = current.copy(role = null, activeMember = null, busy = false, notice = null, activeCheckJob = null)
        }
        WorkbenchState(
            role = role,
            activeMember = activeMember,
            accounts = accounts.ifEmpty { defaultAccounts() },
            teamMembers = members,
            articles = articles,
            materials = DemoData.materials() + DemoData.realMaterials(),
            transcript = DemoData.transcript(),
            lexicon = current.lexicon,
            lexiconCanEdit = role != Role.WRITER,
            lexiconFeedbackCount = current.lexiconFeedbackCount,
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

    fun setLexicon(entries: List<LexiconEntry>, canEdit: Boolean, feedbackCount: Int? = null) =
        mutate {
            it.copy(
                lexicon = entries,
                lexiconCanEdit = canEdit,
                lexiconFeedbackCount = feedbackCount ?: it.lexiconFeedbackCount
            )
        }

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
        val filtered = filterWhitelistedFindings(enriched, _state.value.lexicon)
        return CheckReport(filtered, base.agreements)
    }

    private fun filterWhitelistedFindings(
        findings: List<Finding>,
        lexicon: List<LexiconEntry>
    ): List<Finding> {
        val wlWords = lexicon
            .filter { it.enabled && it.category.equals("WHITELIST", ignoreCase = true) }
            .map { it.word.trim() }
            .filter { it.isNotEmpty() }
        if (wlWords.isEmpty()) return findings
        return findings.filterNot { finding ->
            val q = finding.quote.trim()
            q.isNotEmpty() && wlWords.any { w -> q == w || (w.length >= 2 && q.contains(w)) }
        }
    }

    private fun checked(article: Article, force: Boolean = false): Article {
        if (!force && article.findings.isNotEmpty()) return article
        val report = checkOf(article)
        val round = (article.checkRound ?: 0) + 1
        val rawMerged = if (force && article.findings.isNotEmpty()) {
            val seen = article.findings.map { Triple(it.paragraphIndex, it.quote, it.category) }.toSet()
            article.findings + report.findings.filter {
                Triple(it.paragraphIndex, it.quote, it.category) !in seen
            }.map { it.copy(round = round) }
        } else {
            report.findings.map { it.copy(round = round) }
        }
        val merged = filterWhitelistedFindings(rawMerged, _state.value.lexicon)
        return article.copy(
            findings = merged,
            checkRound = round,
            checkReady = true,
            checkFresh = true,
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

    /** 改稿（支持写稿人起草/退回修改，也支持审稿人在审核中直接微调并留痕；已签发稿件锁定不可修改）。 */
    fun saveRevision(id: String, title: String, pushText: String, paragraphs: List<String>, note: String) =
        updateArticle(id) { article ->
            if (article.status == ArticleStatus.SIGNED) return@updateArticle article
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
                checkFresh = false,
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

        val ownerNode = ChainMember(0, "写稿人", Role.WRITER, article.ownerName?.ifBlank { null } ?: currentUserName(), "OWNER")
        val existingReviewers = article.chain.filterNot { it.isOwner }.toMutableList()
        val idx = existingReviewers.indexOfFirst { it.name == targetName }
        val targetNode = if (idx >= 0) {
            existingReviewers[idx].copy(status = "PENDING", name = targetName, role = targetRole).also { existingReviewers[idx] = it }
        } else {
            val lvl = existingReviewers.size + 1
            ChainMember(lvl, levelLabel(lvl), targetRole, targetName, "PENDING").also { existingReviewers += it }
        }
        val newChain = listOf(ownerNode) + existingReviewers

        article.copy(
            owner = article.owner ?: Role.WRITER,
            ownerName = ownerNode.name,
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
                actor = ownerNode.name,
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

    /** 审稿人通过并动态转交任意下一位审稿人（禁止转给自己成环）。 */
    fun passToNext(id: String, nextReviewer: String? = null): Boolean {
        val current = _state.value.article(id) ?: return false
        val actorRole = _state.value.role ?: current.handlerRole ?: Role.REVIEW_L1
        val actorName = currentUserName()
        val nextRole = resolveReviewerRole(nextReviewer) ?: when (actorRole) {
            Role.REVIEW_L1 -> Role.REVIEW_L2
            Role.REVIEW_L2 -> Role.FINAL
            else -> Role.FINAL
        }
        val nextName = nextReviewer?.takeIf { it.isNotBlank() } ?: nextRole.displayName
        if (nextName.trim() == actorName.trim()) {
            notify("不能将稿件转交给自己，请选择其他审稿人或直接签发")
            return false
        }
        updateArticle(id) { article ->
            val now = System.currentTimeMillis()
            val updatedChain = article.chain.map { node ->
                if (!node.isOwner && (node.name == actorName || (node.name.isBlank() && node.role == actorRole))) {
                    node.copy(status = "DONE")
                } else node
            }.toMutableList()
            val existingIdx = updatedChain.indexOfFirst { !it.isOwner && it.name == nextName }
            val nextNode = if (existingIdx >= 0) {
                updatedChain[existingIdx].copy(status = "PENDING", name = nextName, role = nextRole).also { updatedChain[existingIdx] = it }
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
        return true
    }

    /** 签发权下放：链上任意当前审稿人均可直接终审签发，动态生成署名行。 */
    fun sign(id: String) = updateArticle(id) { article ->
        val now = System.currentTimeMillis()
        val actorRole = _state.value.role?.takeIf { it.isReviewer } ?: article.handlerRole ?: Role.FINAL
        val actorName = currentUserName()

        val reviewers = article.chain.filterNot { it.isOwner }.toMutableList()
        val idx = reviewers.indexOfFirst { it.name == actorName || (it.name.isBlank() && it.role == actorRole) }
        if (idx >= 0) {
            reviewers[idx] = reviewers[idx].copy(status = "SIGNED")
        } else {
            val lvl = reviewers.size + 1
            reviewers += ChainMember(lvl, levelLabel(lvl), actorRole, actorName, "SIGNED")
        }
        val ownerName = article.ownerName?.ifBlank { null } ?: Role.WRITER.displayName
        val newChain = listOf(ChainMember(0, "写稿人", Role.WRITER, ownerName, "OWNER")) + reviewers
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
            val actorName = currentUserName()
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
                chain = article.chain.map {
                    if (!it.isOwner && (it.name == actorName || (it.name.isBlank() && it.role == actorRole))) {
                        it.copy(status = "RETURNED")
                    } else it
                },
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
            val actorName = currentUserName()
            val comment = ReviewComment(
                id = "c-$now",
                author = actorName,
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
                    actor = actorName,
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

    fun setIssueDispositionLocal(
        id: String,
        issueId: String,
        state: String,
        note: String = ""
    ) {
        val targetFinding = _state.value.article(id)?.findings?.firstOrNull { it.id == issueId }
        val rawQuote = targetFinding?.quote.orEmpty()
        val targetQuote = rawQuote.trim()
        val targetCategory = targetFinding?.category?.name ?: "OTHER"
        val role = _state.value.role
        updateArticle(id) { article ->
            val now = System.currentTimeMillis()
            val actor = currentUserName()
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
        if (state in setOf("CONFIRMED", "FIXED", "IGNORED")) {
            mutate { it.copy(lexiconFeedbackCount = it.lexiconFeedbackCount + 1) }
        }
        if (state == "IGNORED" && isValidAutoPromotePhrase(rawQuote, targetQuote)) {
            localFeedback += LocalFeedbackRecord(
                articleId = id,
                action = "IGNORED",
                quote = targetQuote,
                replacement = "",
                category = targetCategory,
                actorRole = role
            )
            if (localFeedback.size > 100) localFeedback.removeAt(0)
            val distinctArticles = localFeedback
                .filter { it.action == "IGNORED" && it.quote == targetQuote }
                .map { it.articleId }
                .toSet()
            if (distinctArticles.size >= 2 &&
                _state.value.lexicon.none { it.enabled && it.category.equals("WHITELIST", ignoreCase = true) && it.word == targetQuote }
            ) {
                ensureWhitelistLocal(targetQuote, "跨多篇稿件一致忽略自动沉淀")
            }
        }
    }

    private fun isValidAutoPromotePhrase(raw: String, trimmed: String): Boolean {
        if (raw.contains('\n') || raw.contains('\r')) return false
        if (trimmed.length !in 2..12) return false
        if (trimmed.all { it.isDigit() || it in " .,;:!?，。；：！？%％-—–/" }) return false
        return true
    }

    fun ensureWhitelistLocal(word: String, note: String = "审稿忽略后加入单位白名单") {
        val cleanWord = word.trim().take(100)
        if (cleanWord.isEmpty()) return
        val existing = _state.value.lexicon.firstOrNull {
            it.word == cleanWord && it.category.equals("WHITELIST", ignoreCase = true)
        }
        if (existing != null) {
            if (!existing.enabled) {
                val updated = _state.value.lexicon.map { if (it.id == existing.id) it.copy(enabled = true) else it }
                val logItem = LexiconLogEntry(
                    at = System.currentTimeMillis(),
                    actor = currentUserName(),
                    role = _state.value.role?.name ?: "",
                    op = "UPDATE",
                    word = cleanWord,
                    after = "重新启用白名单「$cleanWord」"
                )
                mutate { it.copy(lexicon = updated, lexiconLog = listOf(logItem) + it.lexiconLog) }
            }
            return
        }
        val entry = LexiconEntry(
            id = "lex-wl-${System.currentTimeMillis()}",
            word = cleanWord,
            suggestion = "",
            replacement = null,
            note = note.trim(),
            category = "WHITELIST",
            level = "LOW",
            enabled = true
        )
        val logItem = LexiconLogEntry(
            at = System.currentTimeMillis(),
            actor = currentUserName(),
            role = _state.value.role?.name ?: "",
            op = "CREATE",
            word = cleanWord,
            after = "加入单位白名单「$cleanWord」"
        )
        mutate { it.copy(lexicon = listOf(entry) + it.lexicon, lexiconLog = listOf(logItem) + it.lexiconLog) }
    }

    fun applySuggestion(id: String, findingId: String) = recordAdoption(id, findingId, "ADOPT")

    fun setFindingIgnored(id: String, findingId: String, ignored: Boolean) =
        setIssueDispositionLocal(id, findingId, if (ignored) "IGNORED" else "OPEN")

    fun recordAdoption(
        id: String,
        findingId: String,
        mode: String,
        replacementOverride: String? = null
    ) {
        val beforeFinding = _state.value.article(id)?.findings?.firstOrNull { it.id == findingId }
        val resolvedRep = replacementOverride ?: beforeFinding?.directReplacement ?: beforeFinding?.suggestions?.firstOrNull().orEmpty()
        updateArticle(id) { article ->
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
                    val bodyChanged = reverted != article.paragraphs
                    val updatedFindings = reAnchorFindings(
                        article.findings.map { if (it.id == findingId) it.copy(resolved = false, disposition = null) else it },
                        reverted
                    )
                    val nextVersions = if (bodyChanged && (article.currentVersion?.sealed == true || article.currentVersion?.submittedNo != null)) {
                        val nextNo = (article.versions.maxOfOrNull { it.no } ?: 0) + 1
                        val wc = reverted.sumOf { p -> p.count { !it.isWhitespace() } }
                        article.versions + ArticleVersion(
                            no = nextNo,
                            createdAt = now,
                            author = actor,
                            note = "撤销采纳还原",
                            paragraphs = reverted,
                            submittedNo = null,
                            label = "草稿",
                            authorRole = _state.value.role,
                            sealed = false,
                            wordCount = wc,
                            excerpt = reverted.firstOrNull().orEmpty().take(80)
                        )
                    } else article.versions
                    article.copy(
                        paragraphs = reverted,
                        versions = nextVersions,
                        adoptions = article.adoptions.map { if (it === target) it.copy(undoneAt = now) else it },
                        findings = updatedFindings,
                        checkFresh = if (bodyChanged) false else article.checkFresh,
                        checkSummary = buildSummary(updatedFindings, article.checkRound ?: 1).copy(
                            stale = bodyChanged || (article.checkSummary?.stale == true)
                        ),
                        updatedAt = now
                    )
                }
                else -> {
                    val appliedParagraphs = if (rep.isNotEmpty() || replacementOverride != null) {
                        replaceOnce(article.paragraphs, finding.paragraphIndex, finding.quote, rep)
                    } else article.paragraphs
                    val bodyChanged = appliedParagraphs != article.paragraphs
                    val disp = IssueDisposition("FIXED", actor, _state.value.role?.name, now)
                    val updatedFindings = reAnchorFindings(
                        article.findings.map { if (it.id == findingId) it.copy(resolved = true, disposition = disp) else it },
                        appliedParagraphs
                    )
                    val nextVersions = if (bodyChanged && (article.currentVersion?.sealed == true || article.currentVersion?.submittedNo != null)) {
                        val nextNo = (article.versions.maxOfOrNull { it.no } ?: 0) + 1
                        val wc = appliedParagraphs.sumOf { p -> p.count { !it.isWhitespace() } }
                        val role = _state.value.role ?: Role.WRITER
                        article.versions + ArticleVersion(
                            no = nextNo,
                            createdAt = now,
                            author = actor,
                            note = "采纳替换：${finding.quote.take(16)}",
                            paragraphs = appliedParagraphs,
                            submittedNo = null,
                            label = if (role == Role.WRITER) "草稿" else "${actor}修订",
                            authorRole = role,
                            sealed = false,
                            wordCount = wc,
                            excerpt = appliedParagraphs.firstOrNull().orEmpty().take(80)
                        )
                    } else article.versions
                    article.copy(
                        paragraphs = appliedParagraphs,
                        versions = nextVersions,
                        findings = updatedFindings,
                        checkFresh = if (bodyChanged) false else article.checkFresh,
                        checkSummary = buildSummary(updatedFindings, article.checkRound ?: 1).copy(
                            stale = bodyChanged || (article.checkSummary?.stale == true)
                        ),
                        adoptions = article.adoptions + Adoption(
                            issueId = findingId,
                            mode = "ADOPT",
                            actor = actor,
                            at = now,
                            suggestion = finding.suggestions.firstOrNull() ?: rep,
                            replacement = rep,
                            applied = bodyChanged
                        ),
                        updatedAt = now
                    )
                }
            }
        }
        if (mode == "ADOPT") {
            mutate { it.copy(lexiconFeedbackCount = it.lexiconFeedbackCount + 1) }
            val role = _state.value.role
            val finding = beforeFinding
            if (finding != null && role?.isReviewer == true) {
                val targetCat = when {
                    finding.category == FindingCategory.TYPO ||
                        (finding.category == FindingCategory.OTHER && finding.kind == FindingKind.TYPO) -> "TYPO"
                    finding.category == FindingCategory.WORDING ||
                        (finding.category == FindingCategory.OTHER && finding.kind == FindingKind.STYLE) -> "WORDING"
                    else -> null
                }
                val cleanQuote = finding.quote.trim()
                val cleanRep = resolvedRep.trim()
                if (targetCat != null &&
                    cleanQuote != cleanRep &&
                    isValidAutoPromotePhrase(finding.quote, cleanQuote) &&
                    isValidAutoPromotePhrase(resolvedRep, cleanRep)
                ) {
                    localFeedback += LocalFeedbackRecord(
                        articleId = id,
                        action = "ADOPT",
                        quote = cleanQuote,
                        replacement = cleanRep,
                        category = targetCat,
                        actorRole = role
                    )
                    if (localFeedback.size > 100) localFeedback.removeAt(0)
                    val distinctArticles = localFeedback
                        .filter {
                            it.action == "ADOPT" &&
                                it.actorRole?.isReviewer == true &&
                                it.category == targetCat &&
                                it.quote == cleanQuote &&
                                it.replacement == cleanRep
                        }
                        .map { it.articleId }
                        .toSet()
                    if (distinctArticles.size >= 2 && _state.value.lexicon.none { it.enabled && it.word == cleanQuote }) {
                        ensureLexiconRuleLocal(
                            word = cleanQuote,
                            replacement = cleanRep,
                            category = targetCat,
                            level = if (targetCat == "TYPO") "MEDIUM" else "LOW",
                            note = "跨多篇稿件一致采纳自动沉淀"
                        )
                    }
                }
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
        if (category == "WHITELIST") {
            ensureWhitelistLocal(cleanWord, note.ifBlank { "手动加入单位白名单" })
            return
        }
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
            op = "CREATE",
            word = cleanWord,
            after = "${entry.word} → ${entry.suggestion}"
        )
        mutate { it.copy(lexicon = listOf(entry) + it.lexicon, lexiconLog = listOf(logItem) + it.lexiconLog) }
    }

    fun ensureLexiconRuleLocal(
        word: String,
        replacement: String,
        category: String,
        level: String,
        note: String = "审稿采纳同步词库"
    ) {
        val cleanWord = word.trim()
        val cleanRep = replacement.trim()
        if (cleanWord.isEmpty() || cleanRep.isEmpty()) return
        val existing = _state.value.lexicon.firstOrNull {
            it.word == cleanWord && it.category.equals(category, ignoreCase = true)
        }
        if (existing != null) {
            if (!existing.enabled) {
                val updated = _state.value.lexicon.map {
                    if (it.id == existing.id) it.copy(enabled = true, suggestion = cleanRep, replacement = cleanRep) else it
                }
                val logItem = LexiconLogEntry(
                    at = System.currentTimeMillis(),
                    actor = currentUserName(),
                    role = _state.value.role?.name ?: "",
                    op = "UPDATE",
                    word = cleanWord,
                    after = "$cleanWord → $cleanRep"
                )
                mutate { it.copy(lexicon = updated, lexiconLog = listOf(logItem) + it.lexiconLog) }
            }
            return
        }
        val entry = LexiconEntry(
            id = "lex-${System.currentTimeMillis()}",
            word = cleanWord,
            suggestion = cleanRep,
            replacement = cleanRep,
            note = note.trim(),
            category = category,
            level = level,
            enabled = true
        )
        val logItem = LexiconLogEntry(
            at = System.currentTimeMillis(),
            actor = currentUserName(),
            role = _state.value.role?.name ?: "",
            op = "CREATE",
            word = cleanWord,
            after = "$cleanWord → $cleanRep"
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
        _state.value.userName.ifBlank { "林小舟" }

    private fun resolveReviewerRole(nameOrRole: String?): Role? {
        val raw = nameOrRole?.trim().orEmpty()
        if (raw.isEmpty()) return null
        _state.value.teamMembers.firstOrNull {
            it.name == raw || it.account.equals(raw, ignoreCase = true)
        }?.let { return if (it.role == Role.WRITER) Role.REVIEW_L1 else it.role }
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

    /** 计算离线模式下的权限标志（与后端 workflow.allowed_actions / can_edit 对齐，支持按实名精确匹配当前审稿人）。 */
    private fun enrichLocal(
        article: Article,
        roleOverride: Role? = _state.value.role,
        actorNameOverride: String? = _state.value.userName.takeIf { it.isNotBlank() }
    ): Article {
        val role = roleOverride ?: Role.WRITER
        val actorName = actorNameOverride?.takeIf { it.isNotBlank() } ?: role.displayName
        val owner = article.owner ?: Role.WRITER
        val ownerName = article.ownerName?.takeIf { it.isNotBlank() } ?: owner.displayName
        val isOwner = role == owner && (actorName == ownerName || _state.value.activeMember == null)
        val isHandler = article.status == ArticleStatus.IN_REVIEW &&
            (if (!article.handlerName.isNullOrBlank()) article.handlerName == actorName else article.handlerRole == role)

        val canEdit = when {
            isOwner && (article.status == ArticleStatus.DRAFT || article.status == ArticleStatus.RETURNED) -> true
            isHandler -> true
            else -> false
        }
        val editMode = if (!canEdit) null else if (isOwner) "OWNER" else "REVIEWER"
        val allowed = buildSet {
            if (isOwner && article.status == ArticleStatus.DRAFT) {
                add("SUBMIT")
                add("DELETE")
            }
            if (isOwner && article.status == ArticleStatus.RETURNED) {
                add("RESUBMIT")
            }
            if (isOwner && article.status == ArticleStatus.IN_REVIEW) {
                val lastSubIdx = article.timeline.indexOfLast {
                    it.action == ActorAction.SUBMIT || it.action == ActorAction.RESUBMIT
                }
                val afterSub = if (lastSubIdx >= 0) article.timeline.drop(lastSubIdx + 1) else emptyList()
                val untouched = afterSub.none {
                    it.action == ActorAction.PASS || it.action == ActorAction.COMMENT || it.action == ActorAction.RETURN
                } && article.activity.none { it.action == "REVIEW_EDIT" }
                if (untouched) add("WITHDRAW")
            }
            if (isHandler) {
                add("COMMENT")
                add("RETURN")
                add("PASS")
                add("SIGN")
            }
        }
        return article.copy(
            owner = owner,
            ownerName = ownerName,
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

    private fun buildLocalInbox(
        articles: List<Article>,
        role: Role?,
        actorNameOverride: String? = _state.value.userName.takeIf { it.isNotBlank() }
    ): List<InboxItem> {
        if (role == null) return emptyList()
        val actorName = actorNameOverride?.takeIf { it.isNotBlank() } ?: role.displayName
        val items = mutableListOf<InboxItem>()
        articles.forEach { a ->
            val isHandler = a.status == ArticleStatus.IN_REVIEW &&
                (if (!a.handlerName.isNullOrBlank()) a.handlerName == actorName else a.handlerRole == role)
            if (isHandler) {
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
            if (role == Role.WRITER && a.status == ArticleStatus.RETURNED &&
                (a.ownerName.isNullOrBlank() || a.ownerName == actorName)
            ) {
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
            if (a.status == ArticleStatus.SIGNED &&
                (a.ownerName == actorName || a.chain.any { it.name == actorName })
            ) {
                val signEv = a.timeline.lastOrNull { it.action == ActorAction.SIGN }
                if (signEv != null && signEv.actor != actorName) {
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
        val actorName = s.userName.takeIf { it.isNotBlank() }
        val next = s.articles.map { if (it.id == id) enrichLocal(transform(it), s.role, actorName) else it }
        s.copy(articles = next, inbox = buildLocalInbox(next, s.role, actorName))
    }

    private fun mutate(transform: (WorkbenchState) -> WorkbenchState) {
        _state.value = transform(_state.value)
    }
}
