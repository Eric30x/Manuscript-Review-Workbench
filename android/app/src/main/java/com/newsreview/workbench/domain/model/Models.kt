package com.newsreview.workbench.domain.model

/** 角色。管理员维护词库与账号，不参与稿件审核。 */
enum class Role(val label: String, val duty: String) {
    WRITER("写稿人", "创建稿件、在线编辑、上传稿件、提交前跑 AI 检查"),
    REVIEW_L1("一审 · 编辑初审", "查看 AI 批注、逐条处理、退回或送下一级"),
    REVIEW_L2("二审 · 指导老师复审", "查看 AI 批注与上轮意见、退回或送终审"),
    FINAL("终审 · 负责人", "复核并确认签发，锁定签发版本"),
    PUBLISHER("发布人员", "下载签发版、标记已发布并归档"),
    ADMIN("管理员", "维护敏感词与规范用词词库、账号配置")
}

/** 人工审核的三个环节。AI 预检不是环节，是贯穿每一级的辅助证据层。 */
enum class ReviewStep(val label: String, val role: Role, val order: Int) {
    FIRST("编辑初审", Role.REVIEW_L1, 1),
    SECOND("指导老师二审", Role.REVIEW_L2, 2),
    FINAL("负责人签发", Role.FINAL, 3)
}

enum class ArticleStatus(val label: String) {
    DRAFT("草稿"),
    IN_REVIEW("审核中"),
    RETURNED("已退回"),
    SIGNED("已签发"),
    PUBLISHED("已发布")
}

enum class Channel(val label: String, val hint: String) {
    COLLEGE_WECHAT("校内公众号", "三审齐全后才能发布"),
    SCHOOL_SITE("学校官网", "需终审签发版 + 三审署名"),
    INNER_NOTICE("校内通知", "按校内流程发布")
}

enum class FindingLevel(val label: String) {
    L1("L1 文字层"),
    L2("L2 一致性"),
    L3("L3 判断层")
}

enum class FindingKind(val label: String) {
    TYPO("错别字"),
    BANNED_WORD("敏感词 / 禁用词"),
    STYLE("规范用语"),
    CONSISTENCY("一致性核对"),
    FACT_SUPPORT("事实支撑"),
    CLARITY("表述清晰度"),
    STRUCTURE("篇幅结构")
}

/**
 * 核验类型。与后端 ai/verification.py 的 CATEGORY_LABELS 一一对应。
 * kind 说「这条批注长什么样」，category 说「它在核验哪一类事实」，两者互补。
 */
enum class FindingCategory(val label: String) {
    COUNT("人数统计口径"),
    TIME("时间核验"),
    LOCATION("地点核验"),
    PERSON("人物职务核验"),
    QUOTE("引语核验"),
    SUPPORT("事实支撑"),
    OTHER("其它");

    companion object {
        /** 认不出的取值一律归 OTHER，不抛异常。 */
        fun from(raw: String?): FindingCategory =
            entries.firstOrNull { it.name == raw?.trim()?.uppercase() } ?: OTHER
    }
}

/**
 * 一条证据相对稿件陈述的关系。与后端 verification.RELATION_* 一一对应。
 * 关系由模型判断，但每条引用仍会逐字回材料里校验，判错也只影响提示、不改变最终审核。
 */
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

/**
 * 核验状态。与后端 verification.STATUS_LABELS 一一对应。
 *
 * 前四种由后端确定性算出，后两种只能由人工写入。本地规则引擎产出的批注不带状态
 * （status == null），界面对这种情况回退到 resolved / ignored / needsConfirm 的老口径。
 */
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

/** 证据链的一环：一条可核查的依据。confidence 是这些增量之和，不是拍出来的数。 */
data class Evidence(
    val label: String,
    val delta: Double,
    val source: String? = null,
    val quote: String? = null,
    /** 该条材料相对稿件陈述是支持、冲突还是待判。本地规则引擎默认 UNKNOWN。 */
    val relation: EvidenceRelation = EvidenceRelation.UNKNOWN
)

/** AI 批注。每一条都必须带依据（evidence），拿不准就 needsConfirm。 */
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
    /** 核验类型（在核验什么事实）。本地规则引擎默认 OTHER。 */
    val category: FindingCategory = FindingCategory.OTHER,
    /** 服务端算出的核验状态；本地规则引擎为 null，界面按老口径显示。 */
    val status: VerifyStatus? = null
)

enum class CommentStatus(val label: String) { OPEN("待处理"), DONE("已处理") }

/** 人工批注 / 退改意见。可以来自 AI 建议，也可以是审核人自己写的。 */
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

/**
 * 正式版号的统一显示口径。首页列表、稿件详情、AI 核验页都走这一处，避免各页面各写一套。
 * 草稿 + 已有送审版本时，作者端要能看出「这一稿还没送审，上次送的是第几版」。
 */
fun versionLabelOf(
    isCurrentDraft: Boolean,
    latestSubmittedVersionNo: Int?,
    fallbackRevisionId: Int? = null
): String = when {
    isCurrentDraft && latestSubmittedVersionNo != null -> "待送审草稿 · 上次送审第 $latestSubmittedVersionNo 版"
    isCurrentDraft -> "待送审草稿"
    latestSubmittedVersionNo != null -> "第 $latestSubmittedVersionNo 版"
    fallbackRevisionId != null -> "第 $fallbackRevisionId 版"
    else -> "草稿"
}

/** 一个版本。Word 自带修订默认接受，但把改动记下来留痕。 */
data class ArticleVersion(
    val no: Int,
    val createdAt: Long,
    val author: String,
    val note: String,
    val paragraphs: List<String>,
    val acceptedRevisions: List<TrackedRevision> = emptyList(),
    /**
     * 正式版号。只有送审 / 重新送审成功才产生，草稿修订为 null。
     * 修订 ID（no）用于技术定位，正式版号（submittedNo）只用于显示。
     */
    val submittedNo: Int? = null
) {
    /** 版本标签：送审过的显示「第 N 版」，还是草稿的显示「草稿」。 */
    val displayLabel: String get() = submittedNo?.let { "第 $it 版" } ?: "草稿"
}

enum class ActorAction(val label: String) {
    SUBMIT("提交送审"),
    PASS("通过并送下一审"),
    RETURN("退回修改"),
    COMMENT("添加批注"),
    RESUBMIT("上传新版并重新送审"),
    SIGN("确认签发"),
    PUBLISH("标记已发布")
}

data class TimelineEntry(
    val at: Long,
    val actor: String,
    val role: Role,
    val action: ActorAction,
    val step: ReviewStep?,
    val note: String? = null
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

/** 参考资料。AI 的所有"依据"都必须能指到这些材料的具体行。 */
data class ReferenceMaterial(
    val id: String,
    val name: String,
    val kind: MaterialKind,
    val lines: List<String>
)

/** 录音转写的单句，用于"回听原话"。 */
data class TranscriptCue(
    val id: String,
    val startMs: Long,
    val endMs: Long,
    val speaker: String,
    val text: String
)

data class ArticleImage(
    val caption: String,
    val placeholder: String
)

data class Article(
    val id: String,
    val title: String,
    val pushText: String,
    val paragraphs: List<String>,
    val images: List<ArticleImage> = emptyList(),
    val status: ArticleStatus = ArticleStatus.DRAFT,
    val channel: Channel? = null,
    val currentStep: ReviewStep? = null,
    /** 被退回时所在的环节；改稿重新送审后回到这一级，已通过的环节不重审。 */
    val returnedAt: ReviewStep? = null,
    val returnNote: String? = null,
    val returnedBy: String? = null,
    val passedSteps: Set<ReviewStep> = emptySet(),
    val versions: List<ArticleVersion> = emptyList(),
    val findings: List<Finding> = emptyList(),
    val comments: List<ReviewComment> = emptyList(),
    val timeline: List<TimelineEntry> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val referenceIds: List<String> = emptyList(),
    val signers: Signers? = null,
    val updatedAt: Long = 0L,
    val serverChecked: Boolean = false,
    val reviewedReturnNote: String? = null,
    val allowedActions: Set<String> = emptySet(),
    val summaryVersionNo: Int? = null,
    /** 接口按角色给出的「当前正文是否为草稿」；为 null 时按版本表推算。 */
    val draftOverride: Boolean? = null,
    /** 接口给出的「最近一次正式送审版号」；为 null 时按版本表推算。 */
    val latestSubmittedNoOverride: Int? = null
) {
    val currentVersion: ArticleVersion? get() = versions.maxByOrNull { it.no }

    /** 当前可见正文的修订 ID。送审、AI 核验、查历史原文都用它。 */
    val latestVersionNo: Int? get() = currentVersion?.no ?: summaryVersionNo

    /** 当前可见正文是否尚未送审（草稿）。接口给了就信接口，没给才按版本表推算。 */
    val isCurrentDraft: Boolean get() = draftOverride
        ?: (currentVersion != null && currentVersion?.submittedNo == null)

    /** 最近一次正式送审的版号；首次送审前为 null。 */
    val latestSubmittedVersionNo: Int? get() = latestSubmittedNoOverride
        ?: versions.mapNotNull { it.submittedNo }.maxOrNull()

    /** 正式版号的统一显示口径：首页列表、稿件详情共用一套。 */
    val versionLabel: String get() = versionLabelOf(isCurrentDraft, latestSubmittedVersionNo, latestVersionNo)

    /** AI 核验页的页头口径。 */
    val checkLabel: String get() = when {
        isCurrentDraft -> "草稿核验"
        latestSubmittedVersionNo != null -> "第 $latestSubmittedVersionNo 版核验"
        else -> "第 ${latestVersionNo ?: 1} 版核验"
    }

    /** 按修订 ID 查它所属的正式版号，给历史批注标签用。 */
    fun submittedNoOf(revisionId: Int?): Int? =
        revisionId?.let { id -> versions.firstOrNull { it.no == id }?.submittedNo }

    /** 批注来源的显示标签；查不到时退回「第 N 版」以保留修订号。 */
    fun revisionLabel(revisionId: Int?): String? = revisionId?.let { id ->
        versions.firstOrNull { it.no == id }?.displayLabel ?: "第 $id 版"
    }

    val pendingCount: Int get() = comments.count { it.status == CommentStatus.OPEN }
    val confirmCount: Int get() = findings.count { it.needsConfirm && !it.ignored && !it.resolved }
    val signedLine: String?
        get() = signers?.let { "初审：${it.first}　复审：${it.second}　终审：${it.final}" }
}
