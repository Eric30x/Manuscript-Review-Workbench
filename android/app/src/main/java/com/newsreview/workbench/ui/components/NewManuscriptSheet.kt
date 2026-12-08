package com.newsreview.workbench.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.data.ArticleTemplate
import com.newsreview.workbench.data.BUILTIN_TEMPLATES
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 零摩擦「新建稿件」底栏：在线起草 / 导入 Word（.docx）/ 套用新闻公文模板 / 一键载入样例。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewManuscriptSheet(
    connected: Boolean,
    onCreateBlank: () -> Unit,
    onImportDocx: () -> Unit,
    onImportSample: () -> Unit,
    onPickTemplate: (ArticleTemplate) -> Unit,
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
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            Text("新建稿件", style = AppType.h2, color = AppColors.Ink)

            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                CreatePrimaryTile(
                    icon = Icons.Outlined.EditNote,
                    title = "在线起草",
                    desc = "沉浸稿纸编辑，自动防丢暂存",
                    accent = AppColors.Primary,
                    bg = AppColors.PrimaryContainer,
                    modifier = Modifier.weight(1f),
                    onClick = onCreateBlank
                )
                CreatePrimaryTile(
                    icon = Icons.Outlined.UploadFile,
                    title = "导入 Word",
                    desc = if (connected) "上传 .docx 及参考材料" else "解析本地 .docx 图文表",
                    accent = AppColors.Ai,
                    bg = AppColors.AiBg,
                    modifier = Modifier.weight(1f),
                    onClick = onImportDocx
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                Text("快捷采编模板", style = AppType.cardLabel, color = AppColors.InkFaint)
                BUILTIN_TEMPLATES.forEach { tpl ->
                    Surface(
                        onClick = { onPickTemplate(tpl) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(AppRadius.inner),
                        color = AppColors.Surface2,
                        border = BorderStroke(1.dp, AppColors.Line)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.Description,
                                contentDescription = null,
                                tint = AppColors.InkSoft,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(AppSpacing.md))
                            Column(Modifier.weight(1f)) {
                                Text(tpl.name, style = AppType.rowTitle, color = AppColors.Ink)
                                Text(tpl.title, style = AppType.meta, color = AppColors.InkFaint)
                            }
                            Tag(tpl.tag, AppColors.SurfaceSunken, AppColors.InkSoft)
                        }
                    }
                }
            }

            TextButton(
                onClick = onImportSample,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text("或一键导入内置「校园开放日」演示样例 (.docx)", color = AppColors.Primary)
            }
            Spacer(Modifier.height(AppSpacing.sm))
        }
    }
}

@Composable
private fun CreatePrimaryTile(
    icon: ImageVector,
    title: String,
    desc: String,
    accent: Color,
    bg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(AppRadius.card),
        color = bg.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f))
    ) {
        Column(modifier = Modifier.padding(AppSpacing.lg)) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(AppRadius.tile))
                    .background(AppColors.CardBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.height(AppSpacing.md))
            Text(title, style = AppType.section, color = AppColors.Ink, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(3.dp))
            Text(desc, style = AppType.meta, color = AppColors.InkSoft)
        }
    }
}
