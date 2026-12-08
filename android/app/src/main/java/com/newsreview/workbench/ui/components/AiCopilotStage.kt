package com.newsreview.workbench.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
 * 稿件详情页核心主战场 —— 「小审 AI 副驾驶舞台卡片」。
 *
 * 彻底把 AI 审稿做成视觉与交互主角，而非藏在角落的附属按钮：
 * - 检查进行中：小审切换 SCANNING 扫描激光动效 + 实时分阶段进度条 + 规则/AI 发现计数
 * - 检查完成发现问题：小审切换 ALERT 机灵提醒 + 高/中/低风险统计胶囊 + 一键展开问题台 / 再检一遍
 * - 全部通过或已签发：小审切换 SUCCESS 开心庆祝 + 安心提示
 * - 未检查过：小审 IDLE 呼吸眨眼 + 醒目紫罗兰主按钮「开始 AI 把关」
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
        MascotMood.ALERT -> if (highCount > 0) AppColors.Danger.copy(alpha = 0.35f) else AppColors.Warn.copy(alpha = 0.4f)
        MascotMood.SUCCESS -> AppColors.Success.copy(alpha = 0.35f)
        MascotMood.ERROR -> AppColors.Danger.copy(alpha = 0.4f)
        MascotMood.IDLE -> AppColors.Ai.copy(alpha = 0.30f)
    }
    val containerColor = when (mood) {
        MascotMood.SCANNING -> AppColors.AiBg
        MascotMood.SUCCESS -> AppColors.SuccessBg.copy(alpha = 0.55f)
        MascotMood.ERROR -> AppColors.DangerBg.copy(alpha = 0.55f)
        MascotMood.IDLE -> AppColors.AiBg.copy(alpha = 0.55f)
        MascotMood.ALERT -> AppColors.CardBg
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(tween(AppMotion.medium)),
        shape = RoundedCornerShape(AppRadius.card),
        color = containerColor,
        border = BorderStroke(1.2.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(AppSpacing.lg)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
            ) {
                XiaoShenMascot(mood = mood, size = 56.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)
                    ) {
                        Text(
                            text = when {
                                running -> "小审正在精读核验…"
                                !checkError.isNullOrBlank() -> "小审核验中断"
                                signed -> "已终审签发 · 全文锁定"
                                !article.hasChecked -> "小审 AI 审稿副驾驶"
                                openCount == 0 -> "小审核验全部清零"
                                else -> "小审发现 $openCount 处建议关注"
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
                            summary?.stale == true -> "正文有新改动，建议点击再检一遍（保留历史记录，只追加新疑点）。"
                            summary?.degraded == true -> summary.aiError ?: "已完成本地规则与词库核验（AI 深度核验暂不可用）。"
                            openCount == 0 -> "未发现待处置风险项，文字、口径与材料核验稳健。"
                            else -> "点下方卡片或正文彩色下划线，支持一键改入正文、撤销或标待核实。"
                        }
                        Text(
                            text = subtitle,
                            style = AppType.meta,
                            color = if (!checkError.isNullOrBlank()) AppColors.Danger else AppColors.InkSoft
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
                        if (lowCount > 0) Tag("建议优化 $lowCount", AppColors.PrimaryContainer, AppColors.Primary)
                        val fixedCount = article.findings.count { it.isFixed }
                        if (fixedCount > 0) Tag("已改入 $fixedCount", AppColors.SuccessBg, AppColors.Success)
                    }
                }
                if (summary?.degraded == true) {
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
                                if (!checkError.isNullOrBlank()) "重试 AI 核验" else "立即启动 AI 审稿把关",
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
                                if (openCount > 0) "处理 $openCount 条 AI 批注" else "查看 AI 核验明细",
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
