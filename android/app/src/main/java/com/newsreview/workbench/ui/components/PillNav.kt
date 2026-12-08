package com.newsreview.workbench.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion
import com.newsreview.workbench.ui.theme.AppSpacing

/**
 * 底部浮动胶囊导航（用户点名的那条"灵动岛一样"的底边栏，Figma P1 已定稿）。
 *
 * 全站只有这一份实现：正常业务页由全局 Scaffold 挂上，编辑页 / 详情页这类"沉浸页"不挂。
 * 选中项背后是一枚药丸（78×52 / radius 20），切换时用 spring 弹入，不做位移动画。
 */
data class NavDest(
    val key: String,
    val label: String,
    val icon: ImageVector
)

/** 现有业务里真实存在的四个落脚点，顺序照 Figma P1：工作台 / 稿件 / 词库 / 我的。 */
val AppNavDests: List<NavDest> = listOf(
    NavDest("home", "工作台", Icons.Default.Home),
    NavDest("todo", "稿件", Icons.AutoMirrored.Filled.List),
    NavDest("library", "词库", Icons.Default.Search),
    NavDest("mine", "我的", Icons.Default.Person)
)

@Composable
fun PillNav(
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = 10.dp),
        color = AppColors.CardBg,
        shape = RoundedCornerShape(32.dp),
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppNavDests.forEach { dest ->
                PillNavItem(
                    dest = dest,
                    selected = dest.key == selected,
                    onClick = { onSelect(dest.key) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun PillNavItem(
    dest: NavDest,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tint by animateColorAsState(
        targetValue = if (selected) AppColors.Primary else AppColors.InkFaint,
        animationSpec = androidx.compose.animation.core.tween(AppMotion.fast),
        label = "pillnav-tint"
    )
    val pillAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.62f,
            stiffness = 620f
        ),
        label = "pillnav-pill"
    )
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .height(64.dp)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .width(78.dp)
                    .height(52.dp)
                    .scale(0.86f + 0.14f * pillAlpha)
                    .clip(RoundedCornerShape(20.dp))
                    .background(AppColors.PrimaryContainer.copy(alpha = pillAlpha))
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = dest.icon,
                    contentDescription = dest.label,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = dest.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = tint,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                )
            }
        }
    }
}
