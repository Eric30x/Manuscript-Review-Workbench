package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.metaLine
import com.newsreview.workbench.ui.components.MascotMood
import com.newsreview.workbench.ui.components.XiaoShenMascot
import com.newsreview.workbench.ui.formatTime
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 动态消息收件箱：集中展示转交给我、被退回、已签发、新增批注与审稿修订动态。
 */
@Composable
fun InboxScreen(
    vm: WorkbenchViewModel,
    onBack: () -> Unit,
    onOpenArticle: (String) -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        vm.refreshInbox()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
    ) {
        ScreenTopBar(
            title = "流转动态",
            subtitle = metaLine("${state.userName} · ${state.inbox.size} 条消息"),
            onBack = onBack,
            actions = {
                if (state.connected) {
                    TextButton(onClick = { vm.refresh() }) {
                        Text("刷新", color = AppColors.Primary)
                    }
                }
            }
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(AppSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
        ) {
            if (state.inbox.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(AppRadius.card),
                        color = AppColors.CardBg,
                        border = BorderStroke(1.dp, AppColors.Line)
                    ) {
                        Row(
                            modifier = Modifier.padding(AppSpacing.lg),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
                        ) {
                            XiaoShenMascot(mood = MascotMood.IDLE, size = 46.dp)
                            Column {
                                Text("暂时没有新动态", style = AppType.rowTitle, color = AppColors.Ink)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "有新稿转交给你、稿件被退回或签发完成时，会第一时间出现在这里。",
                                    style = AppType.meta,
                                    color = AppColors.InkSoft
                                )
                            }
                        }
                    }
                }
            } else {
                items(state.inbox, key = { it.id }) { item ->
                    val (bg, fg) = when (item.kind) {
                        "ASSIGNED" -> AppColors.PrimaryContainer to AppColors.Primary
                        "RETURNED" -> AppColors.DangerBg to AppColors.Danger
                        "SIGNED" -> AppColors.SuccessBg to AppColors.Success
                        "REVIEW_EDIT" -> AppColors.AiBg to AppColors.Ai
                        else -> AppColors.SurfaceSunken to AppColors.InkSoft
                    }
                    Surface(
                        onClick = { onOpenArticle(item.articleId) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(AppRadius.inner),
                        color = AppColors.CardBg,
                        border = BorderStroke(1.dp, AppColors.Line)
                    ) {
                        Column(Modifier.padding(AppSpacing.md)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Tag(item.kindLabel, bg, fg)
                                Spacer(Modifier.width(8.dp))
                                Text(item.actor, style = AppType.pill, color = AppColors.InkSoft)
                                Spacer(Modifier.weight(1f))
                                if (item.at > 0L) {
                                    Text(formatTime(item.at), style = AppType.ledger, color = AppColors.InkFaint)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(item.title, style = AppType.rowTitle, color = AppColors.Ink)
                            if (item.note.isNotBlank()) {
                                Spacer(Modifier.height(3.dp))
                                Text(item.note, style = MaterialTheme.typography.bodySmall, color = AppColors.InkSoft)
                            }
                        }
                    }
                }
            }
        }
    }
}
