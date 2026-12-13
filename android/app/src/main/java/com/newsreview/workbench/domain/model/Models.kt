package com.newsreview.workbench.domain.model

/**
 * 工作台角色：1 位写稿人 + 3 位动态审稿人。
 * 级次不在登录时写死，而是入链后按实际顺序动态生成；链上任意审稿人均可转交下一审、退回或直接终审签发。
 */
enum class Role(val label: String, val displayName: String, val duty: String) {
    WRITER("写稿人", "林小舟", "起草稿件、AI 自检、送审与退回修改"),
    REVIEW_L1("编辑", "沈佳", "文字把关、动态转交下一审或直接签发"),
    REVIEW_L2("指导老师", "顾言", "核验导向与事实口径、退回修改或签发"),
    FINAL("负责人", "郑毅", "统筹复核风险稿件、终审签发定稿");

    val initial: String get() = displayName.take(1)
    val isReviewer: Boolean get() = this != WRITER
}

/** 兼容旧单测与旧接口字段的环节枚举。 */
enum class ReviewStep(val label: String, val role: Role, val order: Int) {
    FIRST("编辑初审", Role.REVIEW_L1, 1),
    SECOND("指导老师二审", Role.REVIEW_L2, 2),
    FINAL("负责人签发", Role.FINAL, 3)
}

enum class ArticleStatus(val label: String) {
    DRAFT("草稿"),
    IN_REVIEW("审核中"),
    RETURNED("已退回"),
    SIGNED("已签发")
}

/** 后端 /api/accounts 返回的账号元信息。 */
data class AccountOption(
    val role: Role,
    val name: String,
    val title: String,
    val duty: String,
    val initial: String,
    val account: String = "",
    val department: String = ""
)

/** 团队通讯录成员（与 TeamContactService 前后端契约对齐）。 */
data class TeamMember(
    val id: String,
    val name: String,
    val account: String,
    val department: String,
    val title: String,
    val role: Role = Role.REVIEW_L1,
    val addedAt: Long = 0L,
    val canReview: Boolean = role.isReviewer
) {
    val initial: String get() = name.trim().take(1).ifBlank { "员" }
    val deptAndTitle: String
        get() = listOf(department.trim(), title.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
}

/** 候选用户目录项（用于「添加团队成员」搜索检索）。 */
data class DirectoryUser(
    val id: String,
    val name: String,
    val account: String,
    val department: String,
    val title: String,
    val role: Role = Role.REVIEW_L1
) {
    val initial: String get() = name.trim().take(1).ifBlank { "员" }
    val deptAndTitle: String
        get() = listOf(department.trim(), title.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
}

/** 添加已有用户或新建团队成员账号的入参载荷。 */
data class AddTeamMemberPayload(
    val userId: String? = null,
    val name: String,
    val account: String,
    val initialPassword: String? = null,
    val department: String,
    val title: String,
    val role: Role = Role.REVIEW_L1
)

/** 审核链节点。level=0 为写稿人，1 起为动态入链审稿人。 */
data class ChainMember(
    val level: Int,
    val levelLabel: String,
    val role: Role?,
    val name: String,
    /** OWNER / PENDING / DONE / RETURNED / SIGNED */
    val status: String = "PENDING",
    val memberId: String? = null
) {
    val isOwner: Boolean get() = status == "OWNER" || level == 0
    val isDone: Boolean get() = status == "DONE"
    val isSigned: Boolean get() = status == "SIGNED"
    val isReturned: Boolean get() = status == "RETURNED"
    val isPending: Boolean get() = status == "PENDING"

    val statusLabel: String
        get() = when (status) {
            "OWNER" -> "写稿人"
            "DONE" -> "已通过"
            "SIGNED" -> "已签发"
            "RETURNED" -> "已退回"
            else -> "在办"
        }
}

/** AI 建议的一次处置留痕（复制 / 一键采用 / 撤销）。 */
data class Adoption(
    val issueId: String,
    /** COPY / ADOPT / UNDO */
    val mode: String,
    val actor: String,
    val at: Long,
    val suggestion: String = "",
    val replacement: String? = null,
    val applied: Boolean = false,
    val undoneAt: Long? = null
) {
    val isUndone: Boolean get() = undoneAt != null
}

/** 人工对单条 AI 问题的处置标记。 */
data class IssueDisposition(
    /** CONFIRMED / IGNORED / VERIFY / FIXED / OPEN */
    val state: String,
    val actor: String,
    val role: String? = null,
    val at: Long = 0L,
    val note: String = ""
) {
    val label: String
        get() = when (state) {
            "CONFIRMED" -> "已确认"
            "IGNORED" -> "已忽略"
            "VERIFY" -> "待核实"
            "FIXED" -> "已采纳修改"
            else -> "待处理"
        }
}

enum class FindingLevel(val label: String) {
    L1("L1 文字层"),
    L2("L2 一致性"),
    L3("L3 判断层")
}

enum class FindingKind(val label: String) {
    TYPO("错别字"),
    BANNED_WORD("错敏 / 禁用词"),
    STYLE("规范表述"),
    CONSISTENCY("一致性核对"),
    FACT_SUPPORT("事实支撑"),
    CLARITY("表述清晰度"),
    STRUCTURE("结构与导向")
}

/** 核验类型：覆盖本地确定性规则与 DeepSeek 深度审校的全部分类。 */
enum class FindingCategory(val label: String) {
    TYPO("错别字与语病"),
    SENSITIVE("错敏与禁用表述"),
    WORDING("规范表述"),
    ANONYMIZE("匿名化提示"),
    PUNCT("标点与格式"),
    COUNT("人数统计口径"),
    TIME("时间核验"),
    LOCATION("地点核验"),
    PERSON("人物职务核验"),
    QUOTE("引语核验"),
    SUPPORT("事实支撑"),
    STRUCTURE("结构与导向"),
    OTHER("其它");

    companion object {
        private val LEGACY_ALIASES = mapOf(
            "TIME_PLACE" to "TIME",
            "ENTITY" to "PERSON",
            "UNSUPPORTED" to "SUPPORT"
        )

        fun from(raw: String?): FindingCategory {
            val rawKey = raw?.trim()?.uppercase() ?: return OTHER
            val key = LEGACY_ALIASES[rawKey] ?: rawKey
            return entries.firstOrNull { it.name == key } ?: OTHER
        }
    }
}

enum class EvidenceRelation(val label: String) {
    SUPPORTS("支持"),
    CONFLICTS("冲突"),
    UNKNOWN("待判");

    companion object {
        fun from(raw: String?): EvidenceRelation = when (raw?.trim()?.lowercase()) {
            "supports" -> SUPPORTS
            "conflicts" -> CONFLICTS
            else -> UNKNOWN
        }
    }
}

enum class VerifyStatus(val label: String) {
    SUPPORTED("已有证据支持"),
    CONFLICT("存在证据冲突"),
    MISSING_EVIDENCE("缺乏证据"),
    NEEDS_HUMAN("待人工核实"),
    HUMAN_CONFIRMED("人工已确认"),
    HUMAN_IGNORED("人工已忽略");

    companion object {
        fun from(raw: String?): VerifyStatus? =
            entries.firstOrNull { it.name == raw?.trim()?.uppercase() }
    }
}

data class Evidence(
    val label: String,
    val delta: Double,
    val source: String? = null,
    val quote: String? = null,
    val relation: EvidenceRelation = EvidenceRelation.UNKNOWN
)

data class Finding(
    val id: String,
    val level: FindingLevel,
    val kind: FindingKind,
    val paragraphIndex: Int,
    val start: Int,
    val end: Int,
    val quote: String,
    val title: String,
    val detail: String,
    val evidence: List<Evidence>,
    val confidence: Double,
    val suggestions: List<String> = emptyList(),
    val needsConfirm: Boolean = false,
    val resolved: Boolean = false,
    val ignored: Boolean = false,
    val category: FindingCategory = FindingCategory.OTHER,
    val status: VerifyStatus? = null,
    val replacement: String? = null,
    /** RULE（确定性规则秒检）或 AI（DeepSeek 深度核验）。 */
    val source: String = "RULE",
    /** HIGH / MEDIUM / LOW */
    val risk: String = "MEDIUM",
    /** OK / MOVED / LOST */
    val anchorState: String = "OK",
    val round: Int = 1,
    val disposition: IssueDisposition? = null
) {
    /** 这条问题是否仍需关注（未消失且未被确认/忽略/改入正文）。 */
    val isOpen: Boolean
        get() {
            if (anchorState == "LOST") return false
            val dState = disposition?.state
            if (dState == "CONFIRMED" || dState == "IGNORED" || dState == "FIXED") return false
            return !resolved && !ignored
        }

    val isFixed: Boolean
        get() = resolved || disposition?.state == "FIXED"

    val isIgnoredState: Boolean
        get() = ignored || disposition?.state == "IGNORED"

    val isVerifyMarked: Boolean
        get() = disposition?.state == "VERIFY"

    val isConfirmedState: Boolean
        get() = disposition?.state == "CONFIRMED"

    /** 可以直接替换原文片段的建议文本（仅当是确切替换词时非空）。 */
    val directReplacement: String?
        get() = replacement?.takeIf { it != quote }
}

/** 核验摘要（后端 check_summary 或离线计算）。 */
data class CheckSummary(
    val rounds: Int = 1,
    val lastCheckedAt: Long = 0L,
    val total: Int = 0,
    val open: Int = 0,
    val high: Int = 0,
    val medium: Int = 0,
    val low: Int = 0,
    val byCategory: Map<String, Int> = emptyMap(),
    val stale: Boolean = false,
    val model: String = "",
    val degraded: Boolean = false,
    val aiError: String? = null
)

/** 异步 AI 检查任务实时状态（驱动小墨扫描动效与分阶段进度条）。 */
data class CheckJobStatus(
    val jobId: String,
    val articleId: String,
    val version: Int,
    /** RUNNING / DONE / FAILED */
    val status: String,
    val stage: String,
    val stageLabel: String,
    val progress: Float,
    val found: Int = 0,
    val ruleCount: Int = 0,
    val aiCount: Int = 0,
    val degraded: Boolean = false,
    val aiError: String? = null,
    val error: String? = null
)

enum class CommentStatus(val label: String) { OPEN("待处理"), DONE("已处理") }

data class ReviewComment(
    val id: String,
    val author: String,
    val authorRole: Role,
    val paragraphIndex: Int?,
    val anchorText: String?,
    val text: String,
    val createdAt: Long,
    val status: CommentStatus = CommentStatus.OPEN,
    val fromFindingId: String? = null,
    val sourceVersion: Int? = null
)

enum class RevisionKind(val label: String) { INSERT("插入"), DELETE("删除") }

data class TrackedRevision(val kind: RevisionKind, val text: String)

fun versionLabelOf(
    isCurrentDraft: Boolean,
    latestSubmittedVersionNo: Int?,
    fallbackRevisionId: Int? = null
): String = when {
    isCurrentDraft && latestSubmittedVersionNo != null -> "待送审草稿 · 上次送审第 $latestSubmittedVersionNo 版"
    isCurrentDraft -> "草稿"
    latestSubmittedVersionNo != null -> "第 $latestSubmittedVersionNo 版"
    fallbackRevisionId != null -> "第 $fallbackRevisionId 版"
    else -> "草稿"
}

data class ArticleVersion(
    val no: Int,
    val createdAt: Long,
    val author: String,
    val note: String,
    val paragraphs: List<String>,
    val acceptedRevisions: List<TrackedRevision> = emptyList(),
    val submittedNo: Int? = null,
    val label: String? = null,
    val authorRole: Role? = null,
    val sealed: Boolean = false,
    val wordCount: Int = 0,
    val excerpt: String = ""
) {
    val displayLabel: String
        get() = label?.takeIf { it.isNotBlank() } ?: submittedNo?.let { "第 $it 版" } ?: "草稿"
}

enum class ActorAction(val label: String) {
    SUBMIT("提交送审"),
    PASS("通过并转交"),
    RETURN("退回修改"),
    COMMENT("添加批注"),
    RESUBMIT("修改后重提"),
    SIGN("终审签发"),
    PUBLISH("标记已发布"),
    ADOPT("采纳 AI 建议"),
    COPY_SUGGESTION("复制 AI 建议"),
    WITHDRAW("撤回送审"),
    REVIEW_EDIT("审稿修订正文"),
    ISSUE_MARK("更新核验标记")
}

data class TimelineEntry(
    val at: Long,
    val actor: String,
    val role: Role,
    val action: ActorAction,
    val step: ReviewStep?,
    val note: String? = null,
    val toName: String? = null
)

data class ActivityEntry(
    val action: String,
    val role: Role?,
    val actor: String,
    val at: Long,
    val version: Int? = null,
    val note: String? = null,
    val paragraphIndex: Int? = null,
    val quote: String? = null
)

data class Signers(val first: String, val second: String, val final: String)

data class Attachment(val name: String, val type: String, val size: String)

enum class MaterialKind(val label: String) {
    NOTICE("活动通知"),
    SIGN_IN("签到表"),
    AGENDA("活动议程"),
    TRANSCRIPT("采访录音转写"),
    OTHER("其它参考")
}

data class ReferenceMaterial(
    val id: String,
    val name: String,
    val kind: MaterialKind,
    val lines: List<String>
)

data class TranscriptCue(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val speaker: String,
    val text: String
)

data class ArticleImage(
    val caption: String,
    val placeholder: String = "",
    val bytes: ByteArray? = null,
    val resId: Int = 0,
    val afterParagraph: Int = -1
)

data class ArticleTable(
    val headers: List<String>,
    val rows: List<List<String>>,
    val caption: String? = null,
    val afterParagraph: Int = -1
)

/** 词库词条（前后端统一结构）。 */
data class LexiconEntry(
    val id: String,
    val word: String,
    val suggestion: String,
    val replacement: String? = null,
    val note: String = "",
    /** TYPO / SENSITIVE / WORDING / ANONYMIZE */
    val category: String = "TYPO",
    /** HIGH / MEDIUM / LOW */
    val level: String = "MEDIUM",
    val enabled: Boolean = true
)

/** 词库变更留痕记录。 */
data class LexiconLogEntry(
    val at: Long,
    val actor: String,
    val role: String,
    /** ADD / UPDATE / DELETE */
    val op: String,
    val word: String,
    val before: String? = null,
    val after: String? = null
)

/** 版本演进对比（段落 + 字符级 Diff）。 */
data class DiffOp(val op: String, val text: String)

data class DiffParagraph(
    /** same / added / removed / changed */
    val type: String,
    val ops: List<DiffOp>
)

data class VersionDiff(
    val fromVersion: Int,
    val toVersion: Int,
    val fromLabel: String,
    val toLabel: String,
    val addedChars: Int,
    val removedChars: Int,
    val changedParagraphs: Int,
    val paragraphs: List<DiffParagraph>
)

/** 收件箱动态通知。 */
data class InboxItem(
    val id: String,
    /** ASSIGNED / RETURNED / SIGNED / COMMENT / PASSED / WITHDRAWN / REVIEW_EDIT */
    val kind: String,
    val articleId: String,
    val title: String,
    val actor: String,
    val at: Long,
    val note: String
) {
    val kindLabel: String
        get() = when (kind) {
            "ASSIGNED" -> "待你审稿"
            "RETURNED" -> "被退回"
            "SIGNED" -> "已签发"
            "COMMENT" -> "新批注"
            "PASSED" -> "已流转"
            "WITHDRAWN" -> "已撤回"
            "REVIEW_EDIT" -> "审稿修订"
            else -> "动态"
        }
}

data class Article(
    val id: String,
    val title: String,
    val pushText: String = "",
    val paragraphs: List<String>,
    val images: List<ArticleImage> = emptyList(),
    val tables: List<ArticleTable> = emptyList(),
    val status: ArticleStatus = ArticleStatus.DRAFT,
    val owner: Role? = null,
    val ownerName: String? = null,
    val chain: List<ChainMember> = emptyList(),
    val handler: ChainMember? = null,
    val signLineText: String? = null,
    val checkRound: Int? = null,
    val adoptions: List<Adoption> = emptyList(),
    val resumedLevel: ReviewStep? = null,
    val currentStep: ReviewStep? = null,
    val returnedAt: ReviewStep? = null,
    val returnNote: String? = null,
    val returnedBy: String? = null,
    val returnedByRole: Role? = null,
    val passedSteps: Set<ReviewStep> = emptySet(),
    val versions: List<ArticleVersion> = emptyList(),
    val findings: List<Finding> = emptyList(),
    val comments: List<ReviewComment> = emptyList(),
    val timeline: List<TimelineEntry> = emptyList(),
    val activity: List<ActivityEntry> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val referenceIds: List<String> = emptyList(),
    val signers: Signers? = null,
    val updatedAt: Long = 0L,
    val serverChecked: Boolean = false,
    val reviewedReturnNote: String? = null,
    val allowedActions: Set<String> = emptySet(),
    val summaryVersionNo: Int? = null,
    val draftOverride: Boolean? = null,
    val latestSubmittedNoOverride: Int? = null,
    val canEdit: Boolean = false,
    val editMode: String? = null,
    val canDelete: Boolean = false,
    val excerpt: String = "",
    val wordCount: Int = 0,
    val checkSummary: CheckSummary? = null,
    val checkRequired: Boolean = false,
    val checkReady: Boolean = false,
    val checkFresh: Boolean? = null,
    val listIssueOpen: Int = 0,
    val listIssueHigh: Int = 0
) {
    val currentVersion: ArticleVersion? get() = versions.maxByOrNull { it.no }
    val latestVersionNo: Int? get() = currentVersion?.no ?: summaryVersionNo

    val isCurrentDraft: Boolean
        get() = draftOverride ?: (currentVersion != null && currentVersion?.submittedNo == null)

    val latestSubmittedVersionNo: Int?
        get() = latestSubmittedNoOverride ?: versions.mapNotNull { it.submittedNo }.maxOrNull()

    val versionLabel: String get() = versionLabelOf(isCurrentDraft, latestSubmittedVersionNo, latestVersionNo)

    val checkLabel: String
        get() = when {
            isCurrentDraft -> "草稿 AI 核验"
            latestSubmittedVersionNo != null -> "第 $latestSubmittedVersionNo 版 AI 核验"
            else -> "第 ${latestVersionNo ?: 1} 版 AI 核验"
        }

    fun submittedNoOf(revisionId: Int?): Int? =
        revisionId?.let { id -> versions.firstOrNull { it.no == id }?.submittedNo }

    fun revisionLabel(revisionId: Int?): String? = revisionId?.let { id ->
        versions.firstOrNull { it.no == id }?.displayLabel ?: "第 $id 版"
    }

    val pendingCount: Int get() = comments.count { it.status == CommentStatus.OPEN }
    val openFindingCount: Int
        get() = if (findings.isNotEmpty() || checkSummary != null) {
            checkSummary?.open ?: findings.count { it.isOpen }
        } else {
            listIssueOpen
        }
    val highFindingCount: Int
        get() = if (findings.isNotEmpty() || checkSummary != null) {
            checkSummary?.high ?: findings.count { it.isOpen && it.risk == "HIGH" }
        } else {
            listIssueHigh
        }
    val confirmCount: Int get() = findings.count { it.needsConfirm && it.isOpen }

    val displayWordCount: Int
        get() = if (wordCount > 0) wordCount else paragraphs.sumOf { p -> p.count { !it.isWhitespace() } }

    val displayExcerpt: String
        get() = excerpt.ifBlank { paragraphs.firstOrNull().orEmpty().take(80) }

    val hasChecked: Boolean
        get() = checkReady || serverChecked || checkSummary != null || (checkRound ?: 0) > 0

    val isCheckStale: Boolean
        get() = checkSummary?.stale == true || checkFresh == false

    val needsFreshCheckForSubmit: Boolean
        get() = !hasChecked || isCheckStale

    val needsRevisionBeforeResubmit: Boolean
        get() = status == ArticleStatus.RETURNED && !isCurrentDraft

    val signedLine: String?
        get() = signLineText?.takeIf { it.isNotBlank() }
            ?: signers?.let { "初审：${it.first}　复审：${it.second}　终审：${it.final}" }

    val handlerName: String?
        get() = handler?.name ?: chain.firstOrNull { it.role != null && it.isPending }?.name

    val handlerRole: Role?
        get() = handler?.role ?: chain.firstOrNull { it.role != null && it.isPending }?.role ?: currentStep?.role

    val reviewedCount: Int get() = chain.count { !it.isOwner && (it.isDone || it.isSigned) }
    val chainSize: Int get() = chain.count { !it.isOwner }

    fun activeAdoption(issueId: String): Adoption? = adoptions.lastOrNull {
        it.issueId == issueId && it.mode == "ADOPT" && !it.isUndone
    }

    fun isAdopted(issueId: String): Boolean = activeAdoption(issueId) != null
}
