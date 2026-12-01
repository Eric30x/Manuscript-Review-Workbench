package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.domain.rule.WordLists
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.SectionCard
import com.newsreview.workbench.ui.components.FilterChips
import com.newsreview.workbench.ui.components.InfoBanner
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppSpacing

/**
 * 词表页。四类词的区别是"命中之后怎么办"：错别字可直接替换，敏感词只提示，
 * 规范用语给建议说法，匿名化提示盯可识别信息。
 *
 * 版式只做两件事：上面一排可横向滚动的筛选 pill，下面一张对照表。
 * 一个词只占一行「原词 → 建议」，重复出现的通用说明折叠掉（见 WordLists.GENERIC_NOTE）。
 */
@Composable
fun LibraryScreen(vm: WorkbenchViewModel, onBack: () -> Unit) {
    val groups = remember { wordGroups() }
    var filter by remember { mutableIntStateOf(0) }
    val state by vm.state.collectAsStateWithLifecycle()
    val shown = if (filter == 0) groups else listOf(groups[filter - 1])

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
    ) {
        ScreenTopBar(
            title = "词表与规范用语",
            subtitle = "内置 ${WordLists.size} 条 · 命中即报，不判定",
            onBack = onBack
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = AppSpacing.xxl)
        ) {
            item {
                Column(Modifier.padding(horizontal = AppSpacing.lg)) {
                    Spacer(Modifier.height(AppSpacing.md))
                    InfoBanner(
                        if (state.role == Role.ADMIN)
                            "正文里命中的词会直接标色，可按建议一键替换。当前是管理员身份，这张表可增删改并记录改动人。"
                        else
                            "正文里命中的词会直接标色。写稿人按建议改完再送审，审核人据此判断能否对外发布。"
                    )
                }
            }
            item {
                Spacer(Modifier.height(AppSpacing.md))
                FilterChips(
                    options = listOf("全部 ${WordLists.size}") + groups.map { "${it.title} ${it.rules.size}" },
                    selected = filter,
                    onSelect = { filter = it },
                    contentPadding = PaddingValues(horizontal = AppSpacing.lg)
                )
            }
            shown.forEach { group ->
                item(key = group.title) {
                    Spacer(Modifier.height(AppSpacing.md))
                    SectionCard(
                        title = "${group.title} · ${group.rules.size} 条",
                        modifier = Modifier.padding(horizontal = AppSpacing.lg)
                    ) {
                        Column {
                            Text(
                                group.hint,
                                style = MaterialTheme.typography.labelSmall,
                                color = AppColors.InkSoft
                            )
                            Spacer(Modifier.height(AppSpacing.xs))
                            group.rules.forEachIndexed { index, rule ->
                                if (index > 0) HorizontalDivider(thickness = 1.dp, color = AppColors.Line)
                                WordRow(rule, group.accent)
                            }
                        }
                    }
                }
            }
        }
    }
}

private class WordGroup(
    val title: String,
    val hint: String,
    val rules: List<WordLists.WordRule>,
    val accent: Color
)

private fun wordGroups(): List<WordGroup> = listOf(
    WordGroup("错别字", "命中即可改成规范写法，发布前必须清零。", WordLists.typo, AppColors.Danger),
    WordGroup("敏感词 / 禁用词", "只提示，由审核人判断能否对外发布。", WordLists.banned, AppColors.Warn),
    WordGroup("规范用语", "口语或不适合公开稿件的说法，给出更稳妥的替换。", WordLists.style, AppColors.Primary),
    WordGroup("匿名化提示", "能反推出具体单位的表述，对外发布前需确认或改写。", WordLists.anonymize, AppColors.Accent)
)

/** 一行一个词条：原词（分类色）→ 建议（正文色）。说明只在不是通用句时出现。 */
@Composable
private fun WordRow(rule: WordLists.WordRule, accent: Color) {
    val note = rule.note.takeIf { it.isNotBlank() && it != WordLists.GENERIC_NOTE }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = AppSpacing.md)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                rule.word,
                style = MaterialTheme.typography.bodyMedium,
                color = accent,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                " → ",
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.InkFaint
            )
            Text(
                rule.suggestion,
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.Ink,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
        }
        if (note != null) {
            Spacer(Modifier.height(AppSpacing.xxs))
            Text(
                note,
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.InkSoft,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
