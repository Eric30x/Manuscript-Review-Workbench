package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.FindingCategory
import com.newsreview.workbench.domain.model.FindingLevel
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.domain.model.VerifyStatus
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.metaLine
import com.newsreview.workbench.ui.metas
import com.newsreview.workbench.ui.components.AgreementRow
import com.newsreview.workbench.ui.components.EmptyHint
import com.newsreview.workbench.ui.components.FindingCard
import com.newsreview.workbench.ui.components.InfoBanner
import com.newsreview.workbench.ui.components.MascotMood
import com.newsreview.workbench.ui.components.MaterialCompareBox
import com.newsreview.workbench.ui.components.SegmentedRow
import com.newsreview.workbench.ui.components.XiaoMoMascot
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppSpacing

/**
 * AI 预检报告。这里要讲清楚三件事：
 * ① AI 不是一级审核，它不签字、不改变稿件状态；
 * ② 上传了参考材料时，每条结论都给可定位的材料对照；没有材料时只标注疑点；
 * ③ 拿不准就标"待核实"，绝不替审核人下结论。
 */
@Composable
fun AiReportScreen(
    vm: WorkbenchViewModel,
    articleId: String,
    onBack: () -> Unit,
    onOpenArticle: () -> Unit,
    onJump: (Int) -> Unit,
    onOpenMaterials: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val article = state.article(articleId)
    if (article == null) {
        MissingArticleScreen(onBack = onBack)
        return
    }
    if (state.connected) {
        ServerReport(article, state.busy, state.checkError, onBack, { vm.check(articleId) }, onJump)
        return
    }
    val report = remember(article) { vm.reportOf(article.id) }
    val role = state.role
    val clipboard = LocalClipboardManager.current
    var filter by remember { mutableIntStateOf(0) }

    val all = report?.findings.orEmpty()
    val shown = all.filter { finding ->
        when (filter) {
            1 -> finding.level == FindingLevel.L1
            2 -> finding.level == FindingLevel.L2
            3 -> finding.level == FindingLevel.L3
            else -> true
        }
    }.sortedWith(compareBy({ !it.needsConfirm }, { it.level.ordinal }))

    Column(
        modifier = Modifier
            .fillMaxSize()
    ) {
        val reportMood = when {
            all.none { it.isOpen } -> MascotMood.SUCCESS
            else -> MascotMood.ALERT
        }
        ScreenTopBar(
            title = article.checkLabel,
            subtitle = metaLine(article.title),
            onBack = onBack,
            actions = {
                XiaoMoMascot(mood = reportMood, size = 28.dp)
                TextButton(onClick = onOpenMaterials) { Text("材料") }
                TextButton(onClick = onOpenArticle) { Text("看原文") }
            }
        )

        SegmentedRow(
            options = listOf("全部", "文字层", "一致性", "判断层"),
            selected = filter,
            onSelect = { filter = it }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                InfoBanner(
                    "AI 预检不是一级审核：它不签字、不改状态，只是每一级都能调用的辅助证据层。" +
                        "上传参考材料时会给出可定位的出处；没上传时只标疑点，拿不准的一律标成「待核实」。"
                )
            }

            item {
                var expanded by remember { mutableStateOf(false) }
                SectionCard(title = "本次预检") {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "共 ${all.size} 条批注",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AppColors.Ink
                            )
                            Spacer(Modifier.weight(1f))
                            Tag(
                                "${all.count { it.needsConfirm && !it.ignored && !it.resolved }} 条待核实",
                                AppColors.WarnBg,
                                AppColors.Warn
                            )
                        }
                        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                            Text(
                                if (expanded) "收起明细" else "展开明细",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        if (expanded) {
                            Row {
                                Tag(
                                    "${all.count { it.resolved }} 条已采纳",
                                    AppColors.SuccessBg,
                                    AppColors.Success
                                )
                                Spacer(Modifier.width(6.dp))
                                Tag(
                                    "${all.count { it.ignored }} 条已忽略",
                                    AppColors.Line,
                                    AppColors.InkSoft
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                metas(
                                    "L1 文字层 ${all.count { it.level == FindingLevel.L1 }} 条",
                                    "L2 一致性 ${all.count { it.level == FindingLevel.L2 }} 条",
                                    "L3 判断层 ${all.count { it.level == FindingLevel.L3 }} 条"
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = AppColors.InkSoft
                            )
                        }
                    }
                }
            }

            if (shown.isEmpty()) {
                item { EmptyHint("这一层没有待处理的批注。") }
            }

            items(items = shown) { finding ->
                val adopted = article.isAdopted(finding.id)
                val suggestion = finding.suggestions.firstOrNull()
                fun record(mode: String) = vm.recordAdoption(
                    article.id, finding.id, mode,
                    paragraph = finding.paragraphIndex,
                    quote = finding.quote,
                    suggestion = suggestion
                )
                FindingCard(
                    finding = finding,
                    onJump = { onJump(finding.paragraphIndex) },
                    showActions = role != null,
                    onApply = { vm.applySuggestion(article.id, finding.id) },
                    adopted = adopted,
                    onCopy = {
                        // 复制也要留痕：写进剪贴板 + 后端 COPY 记录（§3.3.5）。
                        clipboard.setText(AnnotatedString(suggestion.orEmpty()))
                        record("COPY")
                        vm.notify("已复制建议，并留下处置记录")
                    },
                    onUndo = { record("UNDO") },
                    onToggleIgnore = { vm.setFindingIgnored(article.id, finding.id, !finding.ignored) },
                    onComment = {
                        vm.addComment(
                            article.id,
                            finding.paragraphIndex,
                            finding.quote,
                            "AI 建议：${finding.title}" +
                                (finding.suggestions.firstOrNull()?.let { "，可改为「$it」" } ?: "")
                        )
                    }
                )
            }

            val agreements = report?.agreements.orEmpty()
            if (agreements.isNotEmpty()) {
                item {
                    SectionCard(title = "已核对一致（${agreements.size} 项）") {
                        Column {
                            agreements.forEach { agreement -> AgreementRow(agreement) }
                        }
                    }
                }
            }

            item {
                var expanded by remember { mutableStateOf(false) }
                SectionCard {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "三层怎么分工",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AppColors.Ink,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                onClick = { expanded = !expanded },
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text(
                                    if (expanded) "收起" else "展开",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                        if (expanded) {
                            LevelLine("L1 文字层", "错别字、敏感词、规范用语。词表多模式匹配，能直接定位到字，可一键替换。")
                            LevelLine("L2 一致性", "人名职务、时间、地点、统计口径，与通知 / 签到表 / 议程交叉核对。")
                            LevelLine("L3 判断层", "引语有没有丢限定条件、结论有没有事实支撑、篇幅结构够不够。")
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "拿不准的自动进「待核实」，由审核人定夺。",
                                style = MaterialTheme.typography.labelSmall,
                                color = AppColors.InkSoft
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LevelLine(title: String, detail: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            color = AppColors.Ink,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(84.dp)
        )
        Text(detail, style = MaterialTheme.typography.bodySmall, color = AppColors.InkSoft)
    }
}



@Composable
private fun ServerReport(
    article: Article,
    busy: Boolean,
    checkError: String?,
    onBack: () -> Unit,
    onCheck: () -> Unit,
    onJump: (Int) -> Unit
) {
    // 待核实项置顶：老师一眼先看要人工判断的那几条，已核对支持的后放。
    val ordered = article.findings.sortedWith(
        compareBy({ if (it.needsConfirm) 0 else 1 }, { it.paragraphIndex })
    )
    Column(Modifier.fillMaxSize()) {
        val serverMood = when {
            busy -> MascotMood.SCANNING
            checkError != null -> MascotMood.ERROR
            article.findings.none { it.isOpen } && article.serverChecked -> MascotMood.SUCCESS
            article.findings.isNotEmpty() -> MascotMood.ALERT
            else -> MascotMood.IDLE
        }
        ScreenTopBar(
            title = article.checkLabel,
            subtitle = metaLine(article.title),
            onBack = onBack,
            actions = {
                XiaoMoMascot(
                    mood = serverMood,
                    size = 28.dp,
                    modifier = Modifier.padding(end = AppSpacing.sm)
                )
            }
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            item {
                InfoBanner(
                    "AI 预检不是一级审核：它不签字、不改状态，只是每一级都能调用的辅助证据层。" +
                        "上传参考材料时会给出可定位的出处；没上传时只按稿子本身标疑点，拿不准的会标成「待人工核实」。"
                )
            }
            item {
                SectionCard(title = "核验摘要") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        when {
                            busy -> Tag("核验中…", AppColors.PrimaryContainer, AppColors.Primary)
                            checkError != null -> Tag("请求失败", AppColors.DangerBg, AppColors.Danger)
                            !article.serverChecked -> Tag("尚未核验", AppColors.Line, AppColors.InkSoft)
                            article.findings.isEmpty() -> Tag("未发现疑点", AppColors.SuccessBg, AppColors.Success)
                            else -> Tag("${article.findings.size} 条疑点待核实", AppColors.WarnBg, AppColors.Warn)
                        }
                        Spacer(Modifier.width(AppSpacing.sm))
                        Text(
                            article.checkLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = AppColors.InkFaint
                        )
                    }
                    article.reviewedReturnNote?.let { note ->
                        Spacer(Modifier.height(AppSpacing.sm))
                        Text(
                            "本轮已对照上次退改意见：$note",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.InkSoft
                        )
                    }
                    // 失败态把原因留在页面上，并给一键重试；绝不把失败说成「未发现疑点」。
                    if (checkError != null) {
                        Spacer(Modifier.height(AppSpacing.sm))
                        Text(
                            "上次核验失败：$checkError",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.Danger
                        )
                    }
                    if (article.status != ArticleStatus.SIGNED) {
                        Spacer(Modifier.height(AppSpacing.md))
                        Button(onClick = onCheck, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                when {
                                    busy -> "核验中…"
                                    checkError != null -> "重试核验"
                                    article.serverChecked -> "重新核验"
                                    else -> "一键 AI 检查"
                                }
                            )
                        }
                    }
                }
            }
            items(ordered, key = { it.id }) { finding ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Tag("第 ${finding.paragraphIndex + 1} 段", AppColors.Line, AppColors.InkSoft)
                        if (finding.category != FindingCategory.OTHER) {
                            Spacer(Modifier.width(AppSpacing.sm))
                            Tag(finding.category.label, AppColors.Line, AppColors.InkSoft)
                        }
                        Spacer(Modifier.width(AppSpacing.sm))
                        // 状态由后端 verification 算好，这里只负责上色，不再写死「待人工核实」。
                        val status = finding.status
                        val (statusBg, statusFg) = when (status) {
                            VerifyStatus.CONFLICT, VerifyStatus.HUMAN_CONFIRMED ->
                                AppColors.DangerBg to AppColors.Danger
                            VerifyStatus.SUPPORTED -> AppColors.SuccessBg to AppColors.Success
                            else -> AppColors.WarnBg to AppColors.Warn
                        }
                        Tag(status?.label ?: "待人工核实", statusBg, statusFg)
                    }
                    Spacer(Modifier.height(AppSpacing.sm))
                    Text(
                        finding.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = AppColors.Ink,
                        fontWeight = FontWeight.SemiBold
                    )
                    // 有材料依据才显示对照框；默认折叠，点开才展开摘录，避免长报告被撑成一面墙。
                    if (finding.evidence.isNotEmpty()) {
                        Spacer(Modifier.height(AppSpacing.sm))
                        var showEvidence by remember(finding.id) { mutableStateOf(false) }
                        TextButton(
                            onClick = { showEvidence = !showEvidence },
                            contentPadding = PaddingValues(0.dp)
                        ) {
                            Text(
                                if (showEvidence) "收起材料摘录" else "查看材料摘录（${finding.evidence.size}）›",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        if (showEvidence) {
                            Spacer(Modifier.height(AppSpacing.xs))
                            MaterialCompareBox(
                                paragraphIndex = finding.paragraphIndex,
                                quote = finding.quote,
                                evidence = finding.evidence
                            )
                        }
                    }
                    Spacer(Modifier.height(AppSpacing.sm))
                    Text(finding.detail, style = MaterialTheme.typography.bodySmall, color = AppColors.Ink)
                    if (finding.suggestions.isNotEmpty()) {
                        Spacer(Modifier.height(AppSpacing.xs))
                        Text(
                            "建议改法：${finding.suggestions.joinToString("；")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppColors.Primary
                        )
                    }
                    Spacer(Modifier.height(AppSpacing.xs))
                    TextButton(onClick = { onJump(finding.paragraphIndex) }) { Text("跳到原句") }
                }
            }
        }
    }
}
