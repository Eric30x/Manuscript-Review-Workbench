package com.newsreview.workbench.data

import com.newsreview.workbench.domain.model.ActorAction
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleImage
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.ArticleVersion
import com.newsreview.workbench.domain.model.ArticleTable
import com.newsreview.workbench.domain.model.Attachment
import com.newsreview.workbench.domain.model.ChainMember
import com.newsreview.workbench.domain.model.CommentStatus
import com.newsreview.workbench.domain.model.Evidence
import com.newsreview.workbench.domain.model.EvidenceRelation
import com.newsreview.workbench.domain.model.Finding
import com.newsreview.workbench.domain.model.FindingCategory
import com.newsreview.workbench.domain.model.FindingKind
import com.newsreview.workbench.domain.model.FindingLevel
import com.newsreview.workbench.domain.model.MaterialKind
import com.newsreview.workbench.domain.model.ReferenceMaterial
import com.newsreview.workbench.domain.model.ReviewComment
import com.newsreview.workbench.domain.model.ReviewStep
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.domain.model.Signers
import com.newsreview.workbench.domain.model.TimelineEntry
import com.newsreview.workbench.domain.model.TranscriptCue
import com.newsreview.workbench.domain.model.VerifyStatus

/**
 * 演示数据。全部为虚构内容，不含任何真实单位与人员信息。
 * 演示脚本见项目根目录 README-构建与演示.md。
 */
object DemoData {

    const val MATERIAL_NOTICE = "m-notice"
    const val MATERIAL_SIGN_IN = "m-signin"
    const val MATERIAL_AGENDA = "m-agenda"
    const val MATERIAL_TRANSCRIPT = "m-transcript"

    const val ARTICLE_OPEN_DAY = "a-open-day"
    const val ARTICLE_TRAINING = "a-training"
    const val ARTICLE_CLUB = "a-club"
    const val ARTICLE_SPORTS = "a-sports"

    /** 真实核验样例：稿件进来历公开报道，校名统一改成“本校”，人名均为虚构。 */
    const val ARTICLE_REAL_CHECK = "a-real-check"

    const val MATERIAL_REAL_NOTICE = "rm-notice"
    const val MATERIAL_REAL_SIGNUP = "rm-signup"
    const val MATERIAL_REAL_SIGNIN = "rm-signin"
    const val MATERIAL_REAL_AGENDA = "rm-agenda"
    const val MATERIAL_REAL_TRANSCRIPT = "rm-transcript"

    /**
     * 演示用角色-身份映射（"登录"后按角色显示）。
     * 一律用身份代替姓名：截图会作为提交材料，界面与正文里不留任何人名。
     * 名字里不写级次（§3.1）：第几审由审核链在运行时给，登录时只有一个职务身份。
     */
    val roleNames: Map<Role, String> = mapOf(
        Role.WRITER to Role.WRITER.displayName,
        Role.REVIEW_L1 to Role.REVIEW_L1.displayName,
        Role.REVIEW_L2 to Role.REVIEW_L2.displayName,
        Role.FINAL to Role.FINAL.displayName
    )

    /** 审核链成员。写法与后端 `workflow.chain_members` 一致：第 0 环是写稿人，之后按入链顺序。 */
    private fun member(level: Int, label: String, role: Role, name: String, status: String) =
        ChainMember(level = level, levelLabel = label, role = role, name = name, status = status)

    /** 演示用的一篇"导入 Word"样例，内容见 assets/demo/sample-article.docx。 */
    const val SAMPLE_DOCX_ASSET = "demo/sample-article.docx"

    /** 演示态的送审选人名单。联机时以后端 `GET /api/reviewers` 为准。 */
    fun reviewerPool(): List<ReviewerOption> = listOf(
        ReviewerOption(Role.REVIEW_L1.name, roleNames.getValue(Role.REVIEW_L1)),
        ReviewerOption(Role.REVIEW_L2.name, roleNames.getValue(Role.REVIEW_L2)),
        ReviewerOption(Role.FINAL.name, roleNames.getValue(Role.FINAL))
    )

    fun materials(): List<ReferenceMaterial> = listOf(
        ReferenceMaterial(
            id = MATERIAL_NOTICE,
            name = "关于举办校园开放日的通知",
            kind = MaterialKind.NOTICE,
            lines = listOf(
                "时间：6月15日（周六）9:00-11:30",
                "地点：本校教学科研场所、创客空间",
                "面向对象：高三考生及家长",
                "注意事项：来访者由志愿者分组引导，开放场所内不得触碰设备"
            )
        ),
        ReferenceMaterial(
            id = MATERIAL_SIGN_IN,
            name = "校园开放日签到表",
            kind = MaterialKind.SIGN_IN,
            lines = listOf(
                "志愿者签到 41 人",
                "来访考生与家长签到 126 人",
                "报名系统导出：报名 200 人",
                "备注：报名数为系统预约数，签到数为现场实际登记数"
            )
        ),
        ReferenceMaterial(
            id = MATERIAL_AGENDA,
            name = "校园开放日活动议程",
            kind = MaterialKind.AGENDA,
            lines = listOf(
                "1. 签到与分组（9:00-9:20）",
                "2. 场所参观，讲解：场馆负责人",
                "3. 交流环节，致辞：校团委组织部负责人",
                "主持：本校宣传中心"
            )
        ),
        ReferenceMaterial(
            id = MATERIAL_TRANSCRIPT,
            name = "采访录音转写",
            kind = MaterialKind.TRANSCRIPT,
            lines = listOf(
                "[00:12:04] 校团委负责人：明年我们会启动试点，先在三个院系推，如果评估通过，再考虑全校铺开。",
                "[00:13:41] 场馆负责人：这次开放了教学科研场所、创客空间两处。",
                "[00:15:02] 家长：孩子对机器人方向比较感兴趣。"
            )
        )
    )

    /**
     * 真实核验样例用到的参考材料。内容取自测试稿件的配套文件，是核验时实际喂给模型的原文，
     * 表格行用「列1 | 列2」的形式保留下来，方便在界面里指回具体那一行。
     */
    fun realMaterials(): List<ReferenceMaterial> = listOf(
        ReferenceMaterial(
            id = MATERIAL_REAL_NOTICE,
            name = "活动通知.docx",
            kind = MaterialKind.NOTICE,
            lines = listOf(
                "2026年校园开放日 活动通知",
                "活动时间：6月27日 9:00-16:00",
                "活动地点：南苑体育馆",
                "主办单位：招生就业处",
                "主持人：招生就业处处长 陆明",
                "参加人员：考生及家长"
            )
        ),
        ReferenceMaterial(
            id = MATERIAL_REAL_SIGNUP,
            name = "报名统计.docx",
            kind = MaterialKind.SIGN_IN,
            lines = listOf(
                "报名渠道统计（截至活动前一天）",
                "报名渠道 | 报名人数",
                "线上报名 | 246",
                "现场报名 | 58",
                "合计 | 304"
            )
        ),
        ReferenceMaterial(
            id = MATERIAL_REAL_SIGNIN,
            name = "签到汇总.docx",
            kind = MaterialKind.SIGN_IN,
            lines = listOf(
                "签到统计（按实际到场计）",
                "类别 | 签到人数",
                "考生 | 142",
                "家长 | 144",
                "合计 | 286"
            )
        ),
        ReferenceMaterial(
            id = MATERIAL_REAL_AGENDA,
            name = "活动议程.docx",
            kind = MaterialKind.AGENDA,
            lines = listOf(
                "2026年校园开放日议程",
                "1. 开幕式   主持人：招生就业处处长 陆明",
                "2. 领导致辞 致辞人：校长 周静",
                "3. 招生政策解读 主讲：招生就业处处长 陆明",
                "4. 专题讲座 主讲：外聘专家",
                "5. 校园参观 带队：志愿者"
            )
        ),
        ReferenceMaterial(
            id = MATERIAL_REAL_TRANSCRIPT,
            name = "采访转写.docx",
            kind = MaterialKind.TRANSCRIPT,
            lines = listOf(
                "采访对象：现场家长（省内）",
                "原话：如果指引能再清楚一点、天气再凉快些，走一圈下来心里的大石头就落地了。"
            )
        )
    )

    fun transcript(): List<TranscriptCue> = listOf(
        TranscriptCue(
            id = "cue-1",
            startMs = 12 * 60_000L + 4_000L,
            endMs = 12 * 60_000L + 21_000L,
            speaker = "校团委负责人",
            text = "明年我们会启动试点，先在三个院系推，如果评估通过，再考虑全校铺开。"
        ),
        TranscriptCue(
            id = "cue-2",
            startMs = 13 * 60_000L + 41_000L,
            endMs = 13 * 60_000L + 48_000L,
            speaker = "场馆负责人",
            text = "这次开放了教学科研场所、创客空间两处。"
        ),
        TranscriptCue(
            id = "cue-3",
            startMs = 15 * 60_000L + 2_000L,
            endMs = 15 * 60_000L + 9_000L,
            speaker = "家长",
            text = "孩子对机器人方向比较感兴趣。"
        )
    )

    fun articles(): List<Article> =
        listOf(realCheckArticle(), openDayArticle(), trainingArticle(), clubArticle(), sportsArticle())

    // ------------------------------------------------------------------ 主演示稿件

    private fun openDayArticle(): Article {
        val writer = roleNames.getValue(Role.WRITER)
        val l1 = roleNames.getValue(Role.REVIEW_L1)
        val l2 = roleNames.getValue(Role.REVIEW_L2)
        val paragraphs = listOf(
            "6月15日，本校举办校园开放日，向考生和家长开放了教学科研场所、创客空间。",
            "在大学生志愿者带领下，来访者走进实验场所，观看老师操作精密仪器，了解设备如何用于教学和研究。",
            "考生和家长围绕智能控制、机器人及电力电子技术等方向与现场老师交流，并通过演示了解相关专业的学习内容。",
            "活动邀请校团委负责人出席并致辞。",
            "开放日为来访者提供了走进教学科研场所的机会，也让他们对相关专业的学习和实践有了更直观的认识。",
            "据统计，本次开放日共有 200 人到场，现场反应热烈。",
            "据内部通知，本次活动共投入志愿者 41 人。",
            "受访人在交流中表示「明年将启动试点，先在三个院系推行」。"
        )
        val comments = listOf(
            comment("c-1", l2, Role.REVIEW_L2, null, "校园开放日报名情况", "核实到场人数：标题写“报名情况”，正文写“200 人到场”，推送写“200 人到场”，口径不统一。", CommentStatus.OPEN, hoursAgo = 20, sourceVersion = 1),
            comment("c-2", l2, Role.REVIEW_L2, null, "校园开放日报名情况", "标题表述再精简，尽量压到 20 字以内。", CommentStatus.OPEN, hoursAgo = 20, sourceVersion = 1),
            comment("c-3", l2, Role.REVIEW_L2, 1, "在大学生志愿者带领下", "补充清晰的活动日期与时段，读者需要知道是哪一天哪一段。", CommentStatus.OPEN, hoursAgo = 20, sourceVersion = 1),
            comment("c-4", l2, Role.REVIEW_L2, 3, "校团委负责人", "确认嘉宾职务，以活动方确认的信息为准。", CommentStatus.OPEN, hoursAgo = 20, sourceVersion = 1),
            comment("c-5", l2, Role.REVIEW_L2, 5, "200 人到场", "统一报名人数口径，写明是报名还是签到。", CommentStatus.OPEN, hoursAgo = 20, sourceVersion = 1),
            comment("c-6", l2, Role.REVIEW_L2, 7, "明年将启动试点", "核对采访引语，原话里有限定条件，别漏。", CommentStatus.OPEN, hoursAgo = 20, sourceVersion = 1),
            comment("c-7", l2, Role.REVIEW_L2, 6, "据内部通知", "“内部通知”不宜出现在对外发布的稿件里，改为可公开表述。", CommentStatus.OPEN, hoursAgo = 20, sourceVersion = 1),
            comment("c-8", l2, Role.REVIEW_L2, null, "全篇", "标题、正文、推送文案三处口径需统一。", CommentStatus.OPEN, hoursAgo = 20, sourceVersion = 1),
            comment("c-9", l2, Role.REVIEW_L2, 4, "有了更直观的认识", "“更直观的认识”偏主观，改为可核查的表述。", CommentStatus.OPEN, hoursAgo = 20, sourceVersion = 1),
            comment("c-10", l1, Role.REVIEW_L1, 0, "创客空间", "场所名称统一为“创客空间”，与通知一致。", CommentStatus.DONE, hoursAgo = 30, sourceVersion = 1),
            comment("c-11", l1, Role.REVIEW_L1, null, "校园开放日报名情况", "标题去掉口语化表达。", CommentStatus.DONE, hoursAgo = 30, sourceVersion = 1),
            comment("c-12", l1, Role.REVIEW_L1, 2, "电力电子技术", "补上专业方向表述。", CommentStatus.DONE, hoursAgo = 30, sourceVersion = 1)
        )
        val timeline = listOf(
            TimelineEntry(hoursAgo(32), writer, Role.WRITER, ActorAction.SUBMIT, ReviewStep.FIRST, "首次送审"),
            TimelineEntry(hoursAgo(30), l1, Role.REVIEW_L1, ActorAction.PASS, ReviewStep.FIRST, "文字与格式已校，转二审"),
            TimelineEntry(hoursAgo(20), l2, Role.REVIEW_L2, ActorAction.RETURN, ReviewStep.SECOND, "标题人数待核实，核对后重新送审")
        )
        return Article(
            id = ARTICLE_OPEN_DAY,
            title = "校园开放日报名情况",
            pushText = "校园开放日顺利举行，200 人到场",
            paragraphs = paragraphs,
            // 演示"Word 里带进来的图表"：一张现场图 + 一张签到统计表，都按原位置插回正文。
            images = listOf(
                ArticleImage(
                    caption = "图 1｜志愿者带领来访者参观实验场所",
                    placeholder = "开放场所参观现场",
                    resId = com.newsreview.workbench.R.drawable.demo_open_day,
                    afterParagraph = 2
                )
            ),
            tables = listOf(
                ArticleTable(
                    caption = "表 1｜开放日参观预约与到场统计",
                    headers = listOf("时段", "预约人数", "到场人数", "到场率"),
                    rows = listOf(
                        listOf("09:00–11:00", "120", "112", "93.3%"),
                        listOf("14:00–16:00", "96", "88", "91.7%"),
                        listOf("合计", "216", "200", "92.6%")
                    ),
                    afterParagraph = 5
                )
            ),
            status = ArticleStatus.RETURNED,
            owner = Role.WRITER,
            chain = listOf(
                member(0, "写稿人", Role.WRITER, writer, "OWNER"),
                member(1, "初审", Role.REVIEW_L1, l1, "DONE"),
                member(2, "复审", Role.REVIEW_L2, l2, "RETURNED")
            ),
            currentStep = ReviewStep.SECOND,
            returnedAt = ReviewStep.SECOND,
            returnedBy = l2,
            returnNote = "标题人数与实际到场不一致，请核对后重新送审。",
            passedSteps = setOf(ReviewStep.FIRST),
            versions = listOf(
                ArticleVersion(
                    no = 1,
                    createdAt = hoursAgo(32),
                    author = writer,
                    note = "首次提交，由 Word 导入",
                    paragraphs = paragraphs,
                    submittedNo = 1
                )
            ),
            comments = comments,
            timeline = timeline,
            attachments = listOf(
                Attachment("采访录音.m4a", "录音", "6.8 MB"),
                Attachment("活动议程.pdf", "参考材料", "320 KB"),
                Attachment("签到表.xlsx", "参考材料", "18 KB")
            ),
            referenceIds = listOf(MATERIAL_NOTICE, MATERIAL_SIGN_IN, MATERIAL_AGENDA, MATERIAL_TRANSCRIPT),
            updatedAt = hoursAgo(20)
        )
    }

    // ------------------------------------------------------------------ 待初审 / 草稿 / 已签发

    private fun trainingArticle(): Article {
        val writer = roleNames.getValue(Role.WRITER)
        return Article(
            id = ARTICLE_TRAINING,
            title = "本校举办志愿服务培训",
            pushText = "志愿服务培训顺利结束",
            paragraphs = listOf(
                "5月18日，本校举办志愿服务培训，共有 60 名学生参加。",
                "培训内容包括志愿服务礼仪、应急处置与沟通技巧三个部分。",
                "参训学生表示，通过培训对志愿服务的要求有了更清楚的认识。"
            ),
            status = ArticleStatus.IN_REVIEW,
            owner = Role.WRITER,
            chain = listOf(
                member(0, "写稿人", Role.WRITER, writer, "OWNER"),
                member(1, "初审", Role.REVIEW_L1, roleNames.getValue(Role.REVIEW_L1), "PENDING")
            ),
            handler = member(1, "初审", Role.REVIEW_L1, roleNames.getValue(Role.REVIEW_L1), "PENDING"),
            currentStep = ReviewStep.FIRST,
            versions = listOf(ArticleVersion(1, hoursAgo(6), writer, "首次提交", listOf(), submittedNo = 1)),
            timeline = listOf(
                TimelineEntry(hoursAgo(6), writer, Role.WRITER, ActorAction.SUBMIT, ReviewStep.FIRST, "首次送审")
            ),
            updatedAt = hoursAgo(6)
        )
    }

    private fun clubArticle(): Article {
        val writer = roleNames.getValue(Role.WRITER)
        return Article(
            id = ARTICLE_CLUB,
            title = "秋季社团招新活动",
            pushText = "",
            paragraphs = listOf(
                "10月上旬，本校社团开展秋季招新活动，共有 12 个社团参加。",
                "招新现场设置展示与咨询区域，学生按兴趣了解社团情况。"
            ),
            status = ArticleStatus.DRAFT,
            owner = Role.WRITER,
            chain = listOf(member(0, "写稿人", Role.WRITER, writer, "OWNER")),
            currentStep = null,
            versions = listOf(ArticleVersion(1, hoursAgo(26), writer, "草稿", listOf(), submittedNo = null)),
            timeline = emptyList(),
            updatedAt = hoursAgo(26)
        )
    }

    private fun sportsArticle(): Article {
        val writer = roleNames.getValue(Role.WRITER)
        val l1 = roleNames.getValue(Role.REVIEW_L1)
        val l2 = roleNames.getValue(Role.REVIEW_L2)
        val finalSigner = roleNames.getValue(Role.FINAL)
        val signers = Signers(first = l1, second = l2, final = finalSigner)
        return Article(
            id = ARTICLE_SPORTS,
            title = "校运动会顺利闭幕",
            pushText = "校运动会顺利闭幕，运动员表现突出",
            paragraphs = listOf(
                "4月26日，本校组织学生参加校运动会，共有 128 名学生报名参赛。",
                "运动员在田径、球类与趣味项目中完成各项赛事，现场秩序良好。",
                "本校为参赛学生提供了后勤保障与医疗保障服务。"
            ),
            status = ArticleStatus.SIGNED,
            owner = Role.WRITER,
            chain = listOf(
                member(0, "写稿人", Role.WRITER, writer, "OWNER"),
                member(1, "初审", Role.REVIEW_L1, l1, "DONE"),
                member(2, "复审", Role.REVIEW_L2, l2, "DONE"),
                member(3, "终审", Role.FINAL, finalSigner, "SIGNED")
            ),
            signLineText = "初审：$l1　复审：$l2　终审：$finalSigner",
            currentStep = null,
            passedSteps = setOf(ReviewStep.FIRST, ReviewStep.SECOND, ReviewStep.FINAL),
            versions = listOf(
                ArticleVersion(1, hoursAgo(72), writer, "首次提交", listOf(), submittedNo = 1),
                ArticleVersion(2, hoursAgo(48), writer, "按二审意见修改后重提", listOf(), submittedNo = 2)
            ),
            timeline = listOf(
                TimelineEntry(hoursAgo(72), writer, Role.WRITER, ActorAction.SUBMIT, ReviewStep.FIRST, "首次送审"),
                TimelineEntry(hoursAgo(60), l1, Role.REVIEW_L1, ActorAction.PASS, ReviewStep.FIRST, "转二审"),
                TimelineEntry(hoursAgo(48), l2, Role.REVIEW_L2, ActorAction.PASS, ReviewStep.SECOND, "转终审"),
                TimelineEntry(hoursAgo(36), finalSigner, Role.FINAL, ActorAction.SIGN, ReviewStep.FINAL, "同意签发")
            ),
            signers = signers,
            updatedAt = hoursAgo(36)
        )
    }

    // ------------------------------------------------------------------ 真实核验样例

    /**
     * 这一篇是把「真实稿件 + 真实模型核验结果」原样搬进 App 的样例。
     *
     * 稿件正文取自公开报道（校名统一改写为“本校”，人名均为虚构），配套材料就是核验时
     * 实际喂给模型的 5 份 Word。下面 8 条 findings 是后端 ai_review 用 CSU 网关的 DeepSeek
     * 真跑一遍后归一化得到的结果，未做任何手工美化——好处是你在手机上看到的高亮位置、
     * 证据原文、核验状态，和引擎真实产出的东西完全一致。
     *
     * 段落下标口径：标题单独存 title，paragraphs[0] 对应稿件里的第 2 段（P2），依此类推。
     */
    private fun realCheckArticle(): Article {
        val writer = roleNames.getValue(Role.WRITER)
        val paragraphs = listOf(
            "6月28日上午，我校2026年“校园开放日”活动在南苑体育馆举行，吸引了省内外的近400名考生及家长走进校园。",
            "校党委副书记、校长周静出席活动并致辞，党委委员、副校长秦远舟主持开幕式。",
            "上午，求实楼音乐厅内座无虚席。周静重点介绍了学校近年来的办学亮点：拥有国家级一流专业2个、国家级一流课程8门，并与企业共建特色班。",
            "随后，招生就业处副处长陆明详细解读了2026年学校招生政策。",
            "在志愿者带领下，考生及家长探访了AI实训室、虚拟演播厅等前沿教学平台，并参观了宿舍、食堂等生活配套。",
            "“实地走一圈，心里的大石头落地了！”一位来自省内的家长点赞道。",
            "据悉，本次开放日是我校历年最成功的一次招生宣传活动。"
        )
        fun ev(source: String, quote: String, relation: EvidenceRelation) =
            Evidence(label = "材料原文", delta = 0.0, source = source, quote = quote, relation = relation)
        val findings = listOf(
            Finding(
                id = "r-I01", level = FindingLevel.L2, kind = FindingKind.CONSISTENCY,
                paragraphIndex = 0, start = 0, end = 32,
                quote = "6月28日上午，我校2026年“校园开放日”活动在南苑体育馆举行",
                title = "活动日期与通知不一致",
                detail = "稿件称活动于6月28日举行，但活动通知中写明“活动时间：6月27日 9:00-16:00”，两者相差一天，需核实实际举办日期。",
                evidence = listOf(ev("活动通知.docx", "活动时间：6月27日 9:00-16:00", EvidenceRelation.CONFLICTS)),
                confidence = 0.0, suggestions = listOf("向活动主办方核实实际举办日期，若为6月28日需说明通知变更情况，否则应改为6月27日。"),
                needsConfirm = true, category = FindingCategory.TIME, status = VerifyStatus.CONFLICT
            ),
            Finding(
                id = "r-I02", level = FindingLevel.L2, kind = FindingKind.CONSISTENCY,
                paragraphIndex = 0, start = 33, end = 54,
                quote = "吸引了省内外的近400名考生及家长走进校园",
                title = "到场人数与统计口径不符",
                detail = "报名统计合计304人（截至活动前一天），签到汇总实际到场合计286人，均与“近400名”不符。稿件未说明“近400名”的来源及统计口径。",
                evidence = listOf(
                    ev("报名统计.docx", "合计 | 304", EvidenceRelation.CONFLICTS),
                    ev("签到汇总.docx", "合计 | 286", EvidenceRelation.CONFLICTS)
                ),
                confidence = 0.0, suggestions = listOf("补充说明“近400名”是何种口径（如报名、通知发放或预估人数），或依据签到汇总改为286人、依报名统计改为304人。"),
                needsConfirm = true, category = FindingCategory.COUNT, status = VerifyStatus.CONFLICT
            ),
            Finding(
                id = "r-I03", level = FindingLevel.L2, kind = FindingKind.CONSISTENCY,
                paragraphIndex = 3, start = 3, end = 29,
                quote = "招生就业处副处长陆明详细解读了2026年学校招生政策",
                title = "陆明职务与议程不符",
                detail = "稿件称陆明为“招生就业处副处长”，但活动议程和活动通知均记载其为“招生就业处处长”。",
                evidence = listOf(
                    ev("活动议程.docx", "主持人：招生就业处处长 陆明", EvidenceRelation.CONFLICTS),
                    ev("活动通知.docx", "主持人：招生就业处处长 陆明", EvidenceRelation.CONFLICTS)
                ),
                confidence = 0.0, suggestions = listOf("核实陆明现任职务，按官方任命信息统一表述。"),
                needsConfirm = true, category = FindingCategory.PERSON, status = VerifyStatus.CONFLICT
            ),
            Finding(
                id = "r-I04", level = FindingLevel.L2, kind = FindingKind.CONSISTENCY,
                paragraphIndex = 1, start = 0, end = 35,
                quote = "校党委副书记、校长周静出席活动并致辞，党委委员、副校长秦远舟主持开幕式",
                title = "主持人姓名与议程不符",
                detail = "稿件称开幕式由秦远舟主持，但活动议程与活动通知均记载开幕式主持人为招生就业处处长陆明，材料中未出现秦远舟。",
                evidence = listOf(
                    ev("活动议程.docx", "1. 开幕式   主持人：招生就业处处长 陆明", EvidenceRelation.CONFLICTS),
                    ev("活动通知.docx", "主持人：招生就业处处长 陆明", EvidenceRelation.CONFLICTS)
                ),
                confidence = 0.0, suggestions = listOf("向主办方核实开幕式实际主持人，若确为陆明应更正稿件；若秦远舟另有主持安排，需补充材料说明。"),
                needsConfirm = true, category = FindingCategory.PERSON, status = VerifyStatus.CONFLICT
            ),
            Finding(
                id = "r-I05", level = FindingLevel.L3, kind = FindingKind.FACT_SUPPORT,
                paragraphIndex = 2, start = 33, end = 54,
                quote = "拥有国家级一流专业2个、国家级一流课程8门",
                title = "办学数据无材料支撑",
                detail = "“国家级一流专业2个、国家级一流课程8门”在报名统计、活动议程、活动通知、签到汇总、采访转写等全部上传材料中均无记载，没有任何上传材料支持该表述。",
                evidence = emptyList(), confidence = 0.0,
                suggestions = listOf("向学校教务或发展规划部门核实一流专业、一流课程的具体数量，并保留可核对的官方数据来源。"),
                needsConfirm = true, category = FindingCategory.SUPPORT, status = VerifyStatus.MISSING_EVIDENCE
            ),
            Finding(
                id = "r-I06", level = FindingLevel.L3, kind = FindingKind.FACT_SUPPORT,
                paragraphIndex = 2, start = 55, end = 64,
                quote = "并与企业共建特色班",
                title = "共建特色班无材料支撑",
                detail = "“与企业共建特色班”在全部上传材料中均无记载，没有任何上传材料支持该表述。",
                evidence = emptyList(), confidence = 0.0,
                suggestions = listOf("补充校企共建特色班的名称、合作企业及依据材料，或删去该表述。"),
                needsConfirm = true, category = FindingCategory.SUPPORT, status = VerifyStatus.MISSING_EVIDENCE
            ),
            Finding(
                id = "r-I07", level = FindingLevel.L2, kind = FindingKind.CONSISTENCY,
                paragraphIndex = 5, start = 0, end = 31,
                quote = "“实地走一圈，心里的大石头落地了！”一位来自省内的家长点赞道。",
                title = "引语删除了原话限定条件",
                detail = "采访转写原话为“如果指引能再清楚一点、天气再凉快些，走一圈下来心里的大石头就落地了”，带有条件性假设和指向活动不足的限定；稿件引语删去这些限定，使语气由有条件评价变为无条件称赞，改变了原意。",
                evidence = listOf(ev("采访转写.docx", "原话：如果指引能再清楚一点、天气再凉快些，走一圈下来心里的大石头就落地了。", EvidenceRelation.CONFLICTS)),
                confidence = 0.0, suggestions = listOf("按转写原文如实引用，或改为间接引语并保留“如果指引更清楚、天气更凉快”的限定条件。"),
                needsConfirm = true, category = FindingCategory.QUOTE, status = VerifyStatus.CONFLICT
            ),
            Finding(
                id = "r-I08", level = FindingLevel.L3, kind = FindingKind.FACT_SUPPORT,
                paragraphIndex = 6, start = 0, end = 26,
                quote = "据悉，本次开放日是我校历年最成功的一次招生宣传活动。",
                title = "“历年最成功”无材料支撑",
                detail = "“历年最成功的一次招生宣传活动”属于结论性评价，全部上传材料中没有任何历年活动数据或效果评估，无法支撑该表述。",
                evidence = emptyList(), confidence = 0.0,
                suggestions = listOf("补充历年活动的对比数据或主办方评价依据，否则应删去“历年最成功”等结论性表述或改为中性描述。"),
                needsConfirm = true, category = FindingCategory.SUPPORT, status = VerifyStatus.MISSING_EVIDENCE
            )
        )
        return Article(
            id = ARTICLE_REAL_CHECK,
            title = "我校2026年“校园开放日”活动圆满举行",
            pushText = "校园开放日吸引近400名考生及家长走进校园",
            paragraphs = paragraphs,
            status = ArticleStatus.IN_REVIEW,
            owner = Role.WRITER,
            chain = listOf(
                member(0, "写稿人", Role.WRITER, writer, "OWNER"),
                member(1, "初审", Role.REVIEW_L1, roleNames.getValue(Role.REVIEW_L1), "PENDING")
            ),
            handler = member(1, "初审", Role.REVIEW_L1, roleNames.getValue(Role.REVIEW_L1), "PENDING"),
            currentStep = ReviewStep.FIRST,
            versions = listOf(
                ArticleVersion(
                    no = 1,
                    createdAt = hoursAgo(5),
                    author = writer,
                    note = "真实样例：由 Word 导入，已跑真实核验",
                    paragraphs = paragraphs,
                    submittedNo = 1
                )
            ),
            findings = findings,
            timeline = listOf(
                TimelineEntry(hoursAgo(5), writer, Role.WRITER, ActorAction.SUBMIT, ReviewStep.FIRST, "首次送审")
            ),
            attachments = listOf(
                Attachment("活动通知.docx", "参考材料", "35 KB"),
                Attachment("报名统计.docx", "参考材料", "35 KB"),
                Attachment("签到汇总.docx", "参考材料", "35 KB"),
                Attachment("活动议程.docx", "参考材料", "35 KB"),
                Attachment("采访转写.docx", "参考材料", "35 KB")
            ),
            referenceIds = listOf(
                MATERIAL_REAL_NOTICE,
                MATERIAL_REAL_SIGNUP,
                MATERIAL_REAL_SIGNIN,
                MATERIAL_REAL_AGENDA,
                MATERIAL_REAL_TRANSCRIPT
            ),
            updatedAt = hoursAgo(5)
        )
    }

    // ------------------------------------------------------------------ tools

    private fun comment(
        id: String,
        author: String,
        role: Role,
        paragraphIndex: Int?,
        anchor: String?,
        text: String,
        status: CommentStatus,
        hoursAgo: Long,
        sourceVersion: Int? = null
    ) = ReviewComment(
        id = id,
        author = author,
        authorRole = role,
        paragraphIndex = paragraphIndex,
        anchorText = anchor,
        text = text,
        createdAt = now() - hoursAgo * 3600_000L,
        status = status,
        sourceVersion = sourceVersion
    )

    private fun hoursAgo(hours: Long): Long = now() - hours * 3600_000L

    fun now(): Long = System.currentTimeMillis()
}
