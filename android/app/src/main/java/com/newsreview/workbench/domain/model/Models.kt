package com.newsreview.workbench.domain.model

/**
 * 角色。v2 按《前端重构文档》§1.3 收敛为两类：写稿人与审稿人。
 * 发布人员 / 管理员两个账号不再存在（签发即终点，没有发布环节；词库改成内部维护）。
 *
 * 标签里不写"一审／二审／终审"：§3.1 要求级次只在入链后由审核链动态生成，
 * 所以登录页与顶栏"当前身份"只出现账号本身，三个审稿人账号靠职务区分。
 */
enum class Role(val label: String, val duty: String) {
    WRITER("写稿人", "创建稿件、在线编辑、上传稿件、提交前跑 AI 检查"),
    REVIEW_L1("编辑", "查看 AI 批注、逐条处理、退回或送下一审"),
    REVIEW_L2("指导老师", "查看 AI 批注与上轮意见、退回或送下一审"),
    FINAL("负责人", "复核并确认签发，锁定签发版本")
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
    SIGNED("已签发")
}

/**
 * 审核链上的一个节点。level 从 1 起（0 是写稿人），级次文案由后端给，
 * 因为链不再是固定三级：可能两审就签发，也可能同一人二次入链。
 */
data class ChainMember(
    val level: Int,
    val levelLabel: String,
    val role: Role?,
    val name: String,
    /** OWNER / PENDING / DONE / RETURNED / SIGNED */
    val status: String = "PENDING"
) {
    val isOwner: Boolean get() = status == "OWNER" || level == 0
    val isDone: Boolean get() = status == "DONE"
    val isSigned: Boolean get() = status == "SIGNED"
    val isReturned: Boolean get() = status == "RETURNED"
    val isPending: Boolean get() = status == "PENDING"

    /** 链上的状态词。用文字表达状态，不再用彩色圆点。 */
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
    val undoneAt: Long? = null
) {
    val isUndone: Boolean get() = undoneAt != null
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
        /**
         * 后端 main 分支上那套「四类事实核验」的旧类别名，按语义映射到六类：
         * 历史核验结果照常显示编号与配色，不会全掉进「其它」。
         */
        private val LEGACY_ALIASES = mapOf(
            "TIME_PLACE" to "TIME",
            "ENTITY" to "PERSON",
            "UNSUPPORTED" to "SUPPORT",
        )

        /** 认不出的取值一律归 OTHER，不抛异常。 */
        fun from(raw: String?): FindingCategory {
            val rawKey = raw?.trim()?.uppercase() ?: return OTHER
            val key = LEGACY_ALIASES[rawKey] ?: rawKey
            return entries.firstOrNull { it.name == key } ?: OTHER
        }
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
    PUBLISH("标记已发布"),
    /** 采纳 / 复制 AI 建议也算链上动作，要进流转记录（§4.4）。 */
    ADOPT("采纳 AI 建议"),
    COPY_SUGGESTION("复制 AI 建议")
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

/**
 * 稿件里的图。三种来源：
 *  - 从 Word 导入的真实位图（bytes，解析 word/media 目录）；
 *  - 内置演示图的资源 id（resId）；
 *  - 老数据的文字占位（placeholder，仅当上面两者都没有时显示图注）。
 *
 * afterParagraph = 排在第几段之后（-1 表示文末），用来在正文里按原顺序还原。
 */
data class ArticleImage(
    val caption: String,
    val placeholder: String = "",
    val bytes: ByteArray? = null,
    val resId: Int = 0,
    val afterParagraph: Int = -1
)

/**
 * 稿件里的表。按「三线表」渲染（顶线 / 表头下线 / 底线），不做彩色表头。
 * headers 为表头行；rows 为数据行；afterParagraph 与图片同义。
 */
data class ArticleTable(
    val headers: List<String>,
    val rows: List<List<String>>,
    val caption: String? = null,
    val afterParagraph: Int = -1
)

data class Article(
    val id: String,
    val title: String,
    val pushText: String,
    val paragraphs: List<String>,
    val images: List<ArticleImage> = emptyList(),
    /** Word 里的表格，按 afterParagraph 在正文里原位还原。 */
    val tables: List<ArticleTable> = emptyList(),
    val status: ArticleStatus = ArticleStatus.DRAFT,
    /** 写稿人账号。审核链第 0 环，也是"谁能删这份草稿"的判据。 */
    val owner: Role? = null,
    /** 审核链成员（写稿人 + 各审稿人，按入链顺序）。v2 用它画链，不再写死三级。 */
    val chain: List<ChainMember> = emptyList(),
    /** 当前处理人。首屏"谁在处理"就靠它。 */
    val handler: ChainMember? = null,
    /** 后端动态生成的文末署名行；为空时退回按 signers 拼。 */
    val signLineText: String? = null,
    /** 本轮 AI 核验轮次。重新核验时新问题按这个轮次往后追加，旧问题一字不改。 */
    val checkRound: Int? = null,
    /** AI 建议的处置留痕（复制 / 采用 / 撤销）。 */
    val adoptions: List<Adoption> = emptyList(),
    /** 退回后再送审从哪一环继续（后端 resumed_level）。为空时按 returnedAt 兜。 */
    val resumedLevel: ReviewStep? = null,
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
        get() = signLineText?.takeIf { it.isNotBlank() }
            ?: signers?.let { "初审：${it.first}　复审：${it.second}　终审：${it.final}" }

    /** 当前处理人的显示名。链数据缺失时退回按 currentStep 找链成员。 */
    val handlerName: String?
        get() = handler?.name ?: chain.firstOrNull { it.role != null && it.isPending }?.name

    /** 链上已通过的审稿人数（不含写稿人）。 */
    val reviewedCount: Int get() = chain.count { !it.isOwner && (it.isDone || it.isSigned) }

    /** 链上审稿人总数（不含写稿人）。 */
    val chainSize: Int get() = chain.count { !it.isOwner }

    /** 本条建议有没有生效中的采纳记录（用于"撤销"按钮的可用性）。 */
    fun activeAdoption(issueId: String): Adoption? = adoptions.lastOrNull {
        it.issueId == issueId && it.mode == "ADOPT" && !it.isUndone
    }

    /** 这一条建议是否已被采纳且未撤销。 */
    fun isAdopted(issueId: String): Boolean = activeAdoption(issueId) != null
}
