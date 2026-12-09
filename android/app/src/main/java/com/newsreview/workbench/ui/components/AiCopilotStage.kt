package com.newsreview.workbench.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.CheckJobStatus
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 稿件详情页 —— 「小墨 AI 审稿副驾驶」可折叠轻量化舞台卡：
 * - 已完成检查且非扫描态：默认以克制的一行紧凑条呈现，把首屏视野留给稿件正文，随时可展开查看明细或复检；
 * - 扫描中 / 未检查 / 出错时：自动展开显示分阶段进度条或「立即启动 AI 把关」主按钮。
 */
@Composable
fun AiCopilotStage(
    article: Article,
    activeJob: CheckJobStatus?,
    checkError: String?,
    onStartCheck: () -> Unit,
    onOpenFindings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val running = activeJob != null && activeJob.articleId == article.id && activeJob.status == "RUNNING"
    val summary = article.checkSummary
    val openCount = article.openFindingCount
    val highCount = article.highFindingCount
    val medCount = summary?.medium ?: article.findings.count { it.isOpen && it.risk == "MEDIUM" }
    val lowCount = summary?.low ?: article.findings.count { it.isOpen && it.risk == "LOW" }
    val signed = article.status == ArticleStatus.SIGNED

    val forceExpanded = running || !article.hasChecked || !checkError.isNullOrBlank()
    var userExpanded by remember(article.id) { mutableStateOf(false) }
    val expanded = forceExpanded || userExpanded

    val mood = when {
        running -> MascotMood.SCANNING
        !checkError.isNullOrBlank() -> MascotMood.ERROR
        signed -> MascotMood.SUCCESS
        article.hasChecked && openCount == 0 -> MascotMood.SUCCESS
        article.hasChecked && openCount > 0 -> MascotMood.ALERT
        else -> MascotMood.IDLE
    }

    val borderColor = when (mood) {
        MascotMood.SCANNING -> AppColors.Ai
        MascotMood.ALERT -> if (highCount > 0) AppColors.Danger.copy(alpha = 0.28f) else AppColors.Warn.copy(alpha = 0.35f)
        MascotMood.SUCCESS -> AppColors.Success.copy(alpha = 0.30f)
        MascotMood.ERROR -> AppColors.Danger.copy(alpha = 0.4f)
        MascotMood.IDLE -> AppColors.Ai.copy(alpha = 0.28f)
    }
    val containerColor = when (mood) {
        MascotMood.SCANNING -> AppColors.AiBg
        MascotMood.SUCCESS -> AppColors.SuccessBg.copy(alpha = 0.50f)
        MascotMood.ERROR -> AppColors.DangerBg.copy(alpha = 0.50f)
        MascotMood.IDLE -> AppColors.AiBg.copy(alpha = 0.52f)
        MascotMood.ALERT -> AppColors.CardBg
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(tween(AppMotion.medium)),
        shape = RoundedCornerShape(AppRadius.card),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        if (!expanded) {
            // 默认克制折叠条：极小占位，保障正文开阔阅读体验
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { userExpanded = true }
                    .padding(horizontal = AppSpacing.md, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                XiaoMoMascot(mood = mood, size = 34.dp)
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = when {
                                signed -> "已终审签发 · 全文锁定"
                                openCount == 0 -> "小墨核验清零"
                                else -> "小墨发现 $openCount 处待核"
                            },
                            style = AppType.rowTitle,
                            color = AppColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (highCount > 0 && !signed) {
                            Tag("高风险 $highCount", AppColors.DangerBg, AppColors.Danger)
                        }
                    }
                }
                if (!signed && openCount > 0) {
                    FilledTonalButton(
                        onClick = onOpenFindings,
                        modifier = Modifier.height(32.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(AppRadius.chip),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = AppColors.AiBg,
                            contentColor = AppColors.Ai
                        )
                    ) {
                        Text("逐条处理", style = AppType.pill, fontWeight = FontWeight.SemiBold)
                    }
                }
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = "展开小墨详情",
                    tint = AppColors.InkFaint,
                    modifier = Modifier.size(20.dp)
                )
            }
        } else {
            Column(modifier = Modifier.padding(AppSpacing.lg)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
                ) {
                    XiaoMoMascot(mood = mood, size = 54.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)
                        ) {
                            Text(
                                text = when {
                                    running -> "小墨正在精读核验…"
                                    !checkError.isNullOrBlank() -> "小墨核验中断"
                                    signed -> "已终审签发 · 全文锁定"
                                    !article.hasChecked -> "小墨 AI 审稿副驾驶"
                                    openCount == 0 -> "小墨核验全部清零"
                                    else -> "小墨发现 $openCount 处建议关注"
                                },
                                style = AppType.section,
                                color = AppColors.Ink
                            )
                            if (article.checkRound != null && article.checkRound > 0 && !running) {
                                Tag("第 ${article.checkRound} 轮", AppColors.AiBg, AppColors.Ai)
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        AnimatedContent(targetState = running to (activeJob?.stageLabel ?: ""), label = "ai-sub") { (isRun, label) ->
                            val subtitle = when {
                                isRun -> buildString {
                                    append(label.ifBlank { "正在分析稿件…" })
                                    val rc = activeJob?.ruleCount ?: 0
                                    val ac = activeJob?.aiCount ?: 0
                                    if (rc > 0 || ac > 0) append("（已命中 ${rc + ac} 处）")
                                }
                                !checkError.isNullOrBlank() -> checkError
                                signed -> "动态署名与流转记录已归档，可直接导出签发版 Word。"
                                !article.hasChecked -> "秒检错敏词、规范表述、标点与时间人数口径，联动 DeepSeek 深度核对材料。"
                                summary?.stale == true -> "正文有新改动，建议复检（保留历史记录，只追加新疑点）。"
                                summary?.degraded == true -> summary.aiError ?: "已完成本地规则与词库核验（AI 深度核验暂不可用）。"
                                openCount == 0 -> "未发现待处置风险项，文字、口径与材料核验稳健。"
                                else -> "点击正文下划线或下方按钮即可在不遮挡正文的状态下逐条处置。"
                            }
                            Text(
                                text = subtitle,
                                style = AppType.meta,
                                color = if (!checkError.isNullOrBlank()) AppColors.Danger else AppColors.InkSoft
                            )
                        }
                    }
                    if (!forceExpanded) {
                        IconButton(
                            onClick = { userExpanded = false },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ExpandLess,
                                contentDescription = "收起",
                                tint = AppColors.InkFaint,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                val runningJob = activeJob?.takeIf { running }
                if (runningJob != null) {
                    Spacer(Modifier.height(AppSpacing.md))
                    val animProgress by animateFloatAsState(
                        targetValue = runningJob.progress.coerceIn(0.06f, 1f),
                        animationSpec = tween(AppMotion.medium),
                        label = "job-progress"
                    )
                    LinearProgressIndicator(
                        progress = { animProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = AppColors.Ai,
                        trackColor = AppColors.CardBg
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "阶段：${runningJob.stageLabel}",
                            style = AppType.ledger,
                            color = AppColors.AiDeep
                        )
                        Text(
                            text = "${(animProgress * 100).toInt()}%",
                            style = AppType.ledger,
                            color = AppColors.Ai,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else if (!signed) {
                    if (article.hasChecked && openCount > 0) {
                        Spacer(Modifier.height(AppSpacing.md))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (highCount > 0) Tag("高风险 $highCount", AppColors.DangerBg, AppColors.Danger)
                            if (medCount > 0) Tag("中风险 $medCount", AppColors.WarnBg, AppColors.Warn)
                            if (lowCount > 0) Tag("建议 $lowCount", AppColors.PrimaryContainer, AppColors.Primary)
                            val fixedCount = article.findings.count { it.isFixed }
                            if (fixedCount > 0) Tag("已采用 $fixedCount", AppColors.SuccessBg, AppColors.Success)
                        }
                    }
                    AnimatedVisibility(visible = summary?.degraded == true) {
                        Column {
                            Spacer(Modifier.height(AppSpacing.sm))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(AppRadius.chip))
                                    .background(AppColors.WarnBg)
                                    .padding(horizontal = AppSpacing.sm, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.WarningAmber,
                                    contentDescription = null,
                                    tint = AppColors.Warn,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    "已自动降级为本地规则引擎兜底，不影响正常审稿流转",
                                    style = AppType.meta,
                                    color = AppColors.Warn
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(AppSpacing.md))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                    ) {
                        if (!article.hasChecked || !checkError.isNullOrBlank()) {
                            Button(
                                onClick = onStartCheck,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                                shape = RoundedCornerShape(AppRadius.btn),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AppColors.Ai,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (!checkError.isNullOrBlank()) "重试 AI 核验" else "立即启动小墨把关",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        } else {
                            Button(
                                onClick = onOpenFindings,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(42.dp),
                                shape = RoundedCornerShape(AppRadius.btn),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AppColors.Ai,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (openCount > 0) "逐条处理 $openCount 条批注" else "查看核验明细",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            OutlinedButton(
                                onClick = onStartCheck,
                                modifier = Modifier.height(42.dp),
                                shape = RoundedCornerShape(AppRadius.btn),
                                border = BorderStroke(1.dp, AppColors.Ai.copy(alpha = 0.45f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Ai)
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("复检")
                            }
                        }
                    }
                }
            }
        }
    }
}
