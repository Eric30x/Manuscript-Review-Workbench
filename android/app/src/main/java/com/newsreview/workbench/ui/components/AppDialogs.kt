package com.newsreview.workbench.ui.components

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.newsreview.workbench.domain.model.Channel
import com.newsreview.workbench.domain.model.Article
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing

/** 送审前选发布渠道。渠道决定了后面要满足哪些硬性要求（例如官网必须有三审署名行）。 */
@Composable
fun ChannelPickerDialog(onDismiss: () -> Unit, onConfirm: (Channel) -> Unit) {
    var picked by remember { mutableStateOf(Channel.COLLEGE_WECHAT) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择发布渠道") },
        text = {
            Column {
                Text(
                    "渠道决定后续要满足的硬性要求。",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.InkSoft
                )
                Spacer(Modifier.height(8.dp))
                Channel.entries.forEach { channel ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { picked = channel }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = picked == channel, onClick = { picked = channel })
                        Column {
                            Text(channel.label, color = AppColors.Ink)
                            Text(
                                channel.hint,
                                style = MaterialTheme.typography.labelSmall,
                                color = AppColors.InkSoft
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(picked) }) { Text("确认送审") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 通用"填一句话再确认"弹窗：退回修改要填意见，保存要填版本说明。 */
@Composable
fun NoteInputDialog(
    title: String,
    label: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(label) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(note) }, enabled = note.isNotBlank()) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
fun SubmitDocumentDialog(
    drafts: List<Article>,
    onPickDraft: (Article) -> Unit,
    onImportWord: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("提交稿件") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "先选一份要提交的稿件；还没写过，就导入 Word 新建。",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.InkSoft
                )
                Spacer(Modifier.height(AppSpacing.md))
                Text("已有草稿", style = MaterialTheme.typography.labelMedium, color = AppColors.InkSoft)
                Spacer(Modifier.height(AppSpacing.sm))
                if (drafts.isEmpty()) {
                    Text(
                        "还没有草稿。导入 Word 后会生成一份新的。",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.InkFaint
                    )
                } else {
                    drafts.forEach { draft ->
                        Surface(
                            onClick = { onPickDraft(draft) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(AppRadius.inner),
                            color = AppColors.CardBg,
                            border = BorderStroke(1.dp, AppColors.Line)
                        ) {
                            Column(Modifier.padding(AppSpacing.md)) {
                                Text(
                                    draft.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = AppColors.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(AppSpacing.xs))
                                Text(
                                    draft.versionLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AppColors.InkFaint
                                )
                            }
                        }
                        Spacer(Modifier.height(AppSpacing.sm))
                    }
                }
                Spacer(Modifier.height(AppSpacing.xs))
                Text("或者", style = MaterialTheme.typography.labelMedium, color = AppColors.InkFaint)
                TextButton(onClick = onImportWord) { Text("导入 Word · 支持 .docx") }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@Composable
fun WordUploadDialog(
    revision: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onUpload: (Uri, List<Uri>) -> Unit,
    error: String? = null
) {
    val docx = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    var manuscript by remember { mutableStateOf<Uri?>(null) }
    var materials by remember { mutableStateOf(emptyList<Uri>()) }
    val resolver = LocalContext.current.contentResolver
    val manuscriptName = remember(manuscript) { displayNameOf(resolver, manuscript) }
    val materialNames = remember(materials) { materials.map { displayNameOf(resolver, it) } }
    val openManuscript = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) manuscript = it
    }
    val openMaterials = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        if (it.isNotEmpty()) materials = it
    }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (revision) "上传新版 Word" else "上传稿件") },
        text = {
            Column {
                TextButton(onClick = { openManuscript.launch(arrayOf(docx, "application/octet-stream")) }, enabled = !busy) {
                    Text(if (manuscript == null) "选择稿件 .docx" else "稿件已选 · 重新选择")
                }
                if (manuscriptName != null) {
                    Text(
                        "稿件正文：$manuscriptName",
                        style = MaterialTheme.typography.labelSmall,
                        color = AppColors.Ink
                    )
                }
                TextButton(onClick = { openMaterials.launch(arrayOf(docx, "application/octet-stream")) }, enabled = !busy) {
                    Text(if (materials.isEmpty()) "参考材料 · 选填" else "参考材料 · 重新选择")
                }
                if (materialNames.isNotEmpty()) {
                    materialNames.forEach { name ->
                        Text(
                            "参考材料：${name ?: "（无法读取文件名）"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = AppColors.Ink
                        )
                    }
                }
                Text(
                    "参考材料是选填的：不上传时，AI 只按稿子本身找错别字、语病和表达问题；" +
                        "上传通知 / 签到表 / 议程后，才会把时间、人数、职务等逐条与材料对照。",
                    style = MaterialTheme.typography.labelSmall,
                    color = AppColors.InkSoft
                )
                if (revision) Text("未选择新材料时会沿用上一版材料。")
                // 上传失败时把原因留在弹窗里：否则提示条会被弹窗挡住，看起来像"点了没反应"。
                if (error != null) Text(error, style = MaterialTheme.typography.labelSmall, color = AppColors.Danger)
            }
        },
        confirmButton = {
            TextButton(
                enabled = manuscript != null && !busy,
                onClick = { manuscript?.let { onUpload(it, materials) } }
            ) { Text(if (busy) "上传中…" else "上传") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") } }
    )
}

/** 读一次真实文件名（如「校园开放日.docx」），让用户确认选对了哪份，而不是只看到「已选 1 份」。 */
private fun displayNameOf(resolver: android.content.ContentResolver, uri: Uri?): String? {
    val target = uri ?: return null
    return runCatching {
        resolver.query(target, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()
}

@Composable
fun AnchoredNoteDialog(
    paragraphs: List<String>,
    initialParagraph: Int,
    initialQuote: String?,
    returning: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Int, String, String) -> Unit
) {
    var index by remember { mutableStateOf(initialParagraph.coerceIn(0, paragraphs.lastIndex)) }
    var quote by remember { mutableStateOf(initialQuote ?: paragraphs[index]) }
    var note by remember { mutableStateOf("") }
    fun select(position: Int) {
        index = position
        quote = paragraphs[index]
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (returning) "针对原句退回" else "添加段落批注") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { select(index - 1) }, enabled = index > 0) { Text("上一段") }
                    Text("第 ${index + 1} 段", modifier = Modifier.weight(1f))
                    TextButton(onClick = { select(index + 1) }, enabled = index < paragraphs.lastIndex) {
                        Text("下一段")
                    }
                }
                Text(paragraphs[index], style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = quote, onValueChange = { quote = it }, label = { Text("引用原句或其中一部分") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note, onValueChange = { note = it }, label = { Text("审核意见") },
                    minLines = 2, modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(index, quote.trim(), note.trim()) },
                enabled = quote.isNotBlank() && quote.trim() in paragraphs[index] && note.isNotBlank()
            ) { Text(if (returning) "确认退回" else "保存批注") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
