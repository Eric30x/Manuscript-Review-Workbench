package com.newsreview.workbench.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.domain.model.AccountOption
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.domain.model.ArticleStatus
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 一键多角色切换底栏：在写稿人与各位审稿人之间毫秒切换，直观体验动态审稿链完整闭环。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoleSwitcherSheet(
    currentRole: Role?,
    accounts: List<AccountOption>,
    articles: List<Article>,
    connected: Boolean,
    onPick: (Role) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = AppColors.CardBg,
        shape = RoundedCornerShape(topStart = AppRadius.sheet, topEnd = AppRadius.sheet)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("切换协作视角", style = AppType.h2, color = AppColors.Ink)
                Spacer(Modifier.weight(1f))
                Tag(
                    text = if (connected) "联机实名" else "本地演示",
                    background = if (connected) AppColors.SuccessBg else AppColors.SurfaceSunken,
                    foreground = if (connected) AppColors.Success else AppColors.InkSoft
                )
            }
            Text(
                "随时在写稿人与审稿人之间切换，亲测送审、动态转交、退回修改与直接签发全流程。",
                style = AppType.meta,
                color = AppColors.InkSoft
            )
            Spacer(Modifier.height(AppSpacing.xs))

            accounts.forEach { acc ->
                val active = acc.role == currentRole
                val pending = if (acc.role == Role.WRITER) {
                    articles.count { it.status == ArticleStatus.RETURNED || it.status == ArticleStatus.DRAFT }
                } else {
                    articles.count { it.status == ArticleStatus.IN_REVIEW && it.handlerRole == acc.role }
                }
                Surface(
                    onClick = { onPick(acc.role) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppRadius.inner),
                    color = if (active) AppColors.PrimaryContainer.copy(alpha = 0.55f) else AppColors.Surface2,
                    border = BorderStroke(
                        width = if (active) 1.5.dp else 1.dp,
                        color = if (active) AppColors.Primary else AppColors.Line
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(AppSpacing.md),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(if (active) AppColors.Primary else AppColors.SurfaceSunken),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = acc.initial,
                                style = AppType.rowTitle,
                                color = if (active) AppColors.CardBg else AppColors.Ink
                            )
                        }
                        Spacer(Modifier.width(AppSpacing.md))
                        Column(Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                            ) {
                                Text(acc.name, style = AppType.rowTitle, color = AppColors.Ink)
                                Tag(
                                    text = acc.title,
                                    background = if (acc.role == Role.WRITER) AppColors.AiBg else AppColors.SurfaceSunken,
                                    foreground = if (acc.role == Role.WRITER) AppColors.Ai else AppColors.InkSoft
                                )
                                if (pending > 0) {
                                    Tag(
                                        text = "待办 $pending",
                                        background = AppColors.WarnBg,
                                        foreground = AppColors.Warn
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(acc.duty, style = AppType.meta, color = AppColors.InkFaint)
                        }
                        if (active) {
                            Icon(
                                Icons.Outlined.CheckCircle,
                                contentDescription = "当前角色",
                                tint = AppColors.Primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(AppSpacing.md))
        }
    }
}
