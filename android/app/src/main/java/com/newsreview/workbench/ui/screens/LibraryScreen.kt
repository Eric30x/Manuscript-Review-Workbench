package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.LexiconEntry
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.components.EmptyHint
import com.newsreview.workbench.ui.components.FilterChips
import com.newsreview.workbench.ui.formatTime
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

private val LEX_CATS = listOf(
    "ALL" to "全部",
    "TYPO" to "错别字",
    "SENSITIVE" to "错敏禁用",
    "WORDING" to "规范表述",
    "ANONYMIZE" to "匿名化",
    "WHITELIST" to "单位白名单"
)

/**
 * 词库与编审规范管理页：
 * - 支持全词库搜索、四分类筛选
 * - 审稿人角色支持实时「新增词条」「删除词条」与查看「变更留痕日志」
 * - 新增的词条会立刻生效于小墨的规则引擎秒检
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(vm: WorkbenchViewModel, onBack: () -> Unit) {
    val state by vm.state.collectAsStateWithLifecycle()
    val canEdit = state.lexiconCanEdit || (state.role?.isReviewer == true)

    var filterIdx by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var showAddDialog by remember { mutableStateOf(false) }
    var showLogSheet by remember { mutableStateOf(false) }

    LaunchedEffect(state.connected, state.role) {
        if (state.connected) vm.loadLexicon()
    }

    val selectedCat = LEX_CATS[filterIdx].first
    val shown = state.lexicon.filter { entry ->
        (selectedCat == "ALL" || entry.category == selectedCat) &&
            (query.isBlank() ||
                entry.word.contains(query.trim(), ignoreCase = true) ||
                entry.suggestion.contains(query.trim(), ignoreCase = true) ||
                entry.note.contains(query.trim(), ignoreCase = true))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("词库规范", style = AppType.page, color = AppColors.Ink)
                Text(
                    "共 ${state.lexicon.size} 条 · 已学习 ${state.lexiconFeedbackCount} 条反馈 · " + if (canEdit) "可维护" else "只读",
                    style = AppType.ledger,
                    color = AppColors.InkFaint
                )
            }
            IconButton(onClick = { showLogSheet = true }) {
                Icon(Icons.Outlined.History, contentDescription = "变更留痕", tint = AppColors.InkSoft)
            }
            if (canEdit) {
                Button(
                    onClick = { showAddDialog = true },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier.height(36.dp),
                    shape = RoundedCornerShape(AppRadius.chip),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.Primary, contentColor = Color.White)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("新增", style = AppType.pill)
                }
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("搜索错别字、错敏禁用词或规范表述…", style = AppType.meta) },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null, tint = AppColors.InkFaint, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Outlined.Close, contentDescription = "清除", modifier = Modifier.size(18.dp))
                    }
                }
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.lg),
            shape = RoundedCornerShape(AppRadius.btn),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = AppColors.CardBg,
                unfocusedContainerColor = AppColors.CardBg,
                unfocusedBorderColor = AppColors.Line
            )
        )

        Spacer(Modifier.height(AppSpacing.md))

        FilterChips(
            options = LEX_CATS.map { (key, label) ->
                val cnt = if (key == "ALL") state.lexicon.size else state.lexicon.count { it.category == key }
                "$label $cnt"
            },
            selected = filterIdx,
            onSelect = { filterIdx = it },
            contentPadding = PaddingValues(horizontal = AppSpacing.lg)
        )

        Spacer(Modifier.height(AppSpacing.sm))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = AppSpacing.lg,
                end = AppSpacing.lg,
                top = AppSpacing.xs,
                bottom = 104.dp
            ),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
        ) {
            if (!canEdit) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(AppRadius.inner),
                        color = AppColors.PrimaryContainer.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, AppColors.Primary.copy(alpha = 0.25f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "词库规则由审稿人维护，实时驱动小墨秒检。",
                                style = AppType.meta,
                                color = AppColors.InkSoft,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { vm.switchRole(Role.REVIEW_L1) },
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) {
                                Text("切编辑维护", color = AppColors.Primary, style = AppType.pill)
                            }
                        }
                    }
                }
            }

            if (shown.isEmpty()) {
                item { EmptyHint("没有匹配的词条。") }
            } else {
                items(shown, key = { it.id }) { entry ->
                    LexiconEntryCard(
                        entry = entry,
                        canEdit = canEdit,
                        onDelete = { vm.deleteLexiconEntry(entry.id) }
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddLexiconDialog(
            onConfirm = { word, suggestion, replacement, note, category, level ->
                vm.addLexiconEntry(word, suggestion, replacement, note, category, level) {
                    showAddDialog = false
                }
            },
            onDismiss = { showAddDialog = false }
        )
    }

    if (showLogSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLogSheet = false },
            containerColor = AppColors.CardBg,
            shape = RoundedCornerShape(topStart = AppRadius.sheet, topEnd = AppRadius.sheet)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm)
            ) {
                Text("词库变更留痕", style = AppType.h2, color = AppColors.Ink)
                Spacer(Modifier.height(AppSpacing.md))
                if (state.lexiconLog.isEmpty()) {
                    EmptyHint("暂无词库增删改记录。审稿人维护词库后，每次改动都会记录操作人与时间。")
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.lexiconLog) { log ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(AppRadius.chip),
                                color = AppColors.Surface2,
                                border = BorderStroke(1.dp, AppColors.Line)
                            ) {
                                Column(Modifier.padding(10.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        val (bg, fg, lbl) = when (log.op.uppercase()) {
                                            "ADD", "CREATE" -> Triple(AppColors.SuccessBg, AppColors.Success, "新增")
                                            "DELETE" -> Triple(AppColors.DangerBg, AppColors.Danger, "删除")
                                            "UPDATE" -> Triple(AppColors.PrimaryContainer, AppColors.Primary, "修改")
                                            else -> Triple(AppColors.PrimaryContainer, AppColors.Primary, "修改")
                                        }
                                        Tag(lbl, bg, fg)
                                        Spacer(Modifier.width(8.dp))
                                        Text(log.word, style = AppType.rowTitle, color = AppColors.Ink)
                                        Spacer(Modifier.weight(1f))
                                        Text("${log.actor} · ${formatTime(log.at)}", style = AppType.ledger, color = AppColors.InkFaint)
                                    }
                                    val detail = log.after ?: log.before
                                    if (!detail.isNullOrBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(detail, style = AppType.meta, color = AppColors.InkSoft)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(AppSpacing.lg))
            }
        }
    }
}

@Composable
private fun LexiconEntryCard(
    entry: LexiconEntry,
    canEdit: Boolean,
    onDelete: () -> Unit
) {
    val (bg, fg, catLabel) = when (entry.category) {
        "TYPO" -> Triple(AppColors.DangerBg, AppColors.Danger, "错别字")
        "SENSITIVE" -> Triple(AppColors.WarnBg, AppColors.Warn, "错敏禁用")
        "WORDING" -> Triple(AppColors.PrimaryContainer, AppColors.Primary, "规范表述")
        "WHITELIST" -> Triple(AppColors.SuccessBg, AppColors.Success, "单位白名单")
        else -> Triple(AppColors.AiBg, AppColors.Ai, "匿名化")
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppRadius.inner),
        color = AppColors.CardBg,
        border = BorderStroke(1.dp, AppColors.Line)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (entry.category == "WHITELIST") {
                        Text(entry.word, style = AppType.rowTitle, color = AppColors.Ink, modifier = Modifier.weight(1f, fill = false))
                        Tag(catLabel, bg, fg)
                    } else {
                        Text(entry.word, style = AppType.rowTitle, color = fg)
                        Text("→", color = AppColors.InkFaint)
                        Text(entry.suggestion, style = AppType.rowTitle, color = AppColors.Ink, modifier = Modifier.weight(1f, fill = false))
                        Tag(catLabel, bg, fg)
                    }
                }
                if (entry.note.isNotBlank() && entry.note != "常见错别字") {
                    Spacer(Modifier.height(4.dp))
                    Text(entry.note, style = AppType.meta, color = AppColors.InkSoft)
                }
            }
            if (canEdit) {
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "删除词条",
                        tint = AppColors.InkFaint,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddLexiconDialog(
    onConfirm: (word: String, suggestion: String, replacement: String?, note: String, category: String, level: String) -> Unit,
    onDismiss: () -> Unit
) {
    var word by remember { mutableStateOf("") }
    var suggestion by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var catIdx by remember { mutableIntStateOf(0) }
    val cats = listOf(
        "TYPO" to "错别字",
        "SENSITIVE" to "错敏禁用",
        "WORDING" to "规范表述",
        "ANONYMIZE" to "匿名化",
        "WHITELIST" to "单位白名单"
    )
    val isWhitelist = cats[catIdx].first == "WHITELIST"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.CardBg,
        title = { Text("新增编审词条", style = AppType.h2) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = word,
                    onValueChange = { word = it },
                    label = { Text(if (isWhitelist) "白名单词条 *" else "命中原词 *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!isWhitelist) {
                    OutlinedTextField(
                        value = suggestion,
                        onValueChange = { suggestion = it },
                        label = { Text("建议表述 *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = replacement,
                        onValueChange = { replacement = it },
                        label = { Text("一键替换词（选填，留空仅提示）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(if (isWhitelist) "备注说明（选填）" else "规范说明（选填）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FilterChips(
                    options = cats.map { it.second },
                    selected = catIdx,
                    onSelect = { catIdx = it },
                    contentPadding = PaddingValues(0.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cat = cats[catIdx].first
                    val lvl = when (cat) {
                        "SENSITIVE" -> "HIGH"
                        "TYPO", "ANONYMIZE" -> "MEDIUM"
                        else -> "LOW"
                    }
                    onConfirm(
                        word.trim(),
                        if (cat == "WHITELIST") "" else suggestion.trim(),
                        if (cat == "WHITELIST") null else replacement.trim().ifBlank { null },
                        note.trim(),
                        cat,
                        lvl
                    )
                },
                enabled = word.isNotBlank() && (isWhitelist || suggestion.isNotBlank())
            ) {
                Text("保存词条")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
