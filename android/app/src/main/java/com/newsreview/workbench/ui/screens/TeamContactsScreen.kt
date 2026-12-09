package com.newsreview.workbench.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.data.SwitchableIdentity
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.domain.model.TeamMember
import com.newsreview.workbench.ui.ScreenTopBar
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.components.AddTeamMemberSheet
import com.newsreview.workbench.ui.metas
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType

/**
 * 「我的 → 团队通讯录」完整管理页：
 * - 实时读取全局统一团队通讯录数据源（与首页、送审选人页即时同步）
 * - 支持页内搜索、右上角「+ 添加成员」、空状态引导与带二次确认的安全移除
 * - 支持一键切换为该成员视角，便于现场验证「送审给 TA → 切到 TA 视角看到待办」闭环
 */
@Composable
fun TeamContactsScreen(
    vm: WorkbenchViewModel,
    onBack: () -> Unit,
    onSwitchedToMember: () -> Unit = {}
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var searchQuery by remember { mutableStateOf("") }
    var showAddSheet by remember { mutableStateOf(false) }
    var pendingRemove by remember { mutableStateOf<TeamMember?>(null) }

    LaunchedEffect(state.currentMemberId) { vm.refreshTeamMembers() }
    val members = state.teamMembers
    val filtered = remember(members, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) members
        else members.filter { m ->
            m.name.contains(q, ignoreCase = true) ||
                m.account.contains(q, ignoreCase = true) ||
                m.department.contains(q, ignoreCase = true) ||
                m.title.contains(q, ignoreCase = true) ||
                m.role.label.contains(q, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.PageBg)
    ) {
        ScreenTopBar(
            title = "团队通讯录",
            subtitle = metas("${members.size} 位成员", "实时同步至送审选人"),
            onBack = onBack,
            actions = {
                FilledTonalButton(
                    onClick = { showAddSheet = true },
                    modifier = Modifier
                        .padding(end = AppSpacing.xs)
                        .height(34.dp),
                    shape = RoundedCornerShape(AppRadius.chip),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = AppColors.PrimaryContainer,
                        contentColor = AppColors.Primary
                    )
                ) {
                    Icon(Icons.Outlined.PersonAddAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("添加成员", style = AppType.pill, fontWeight = FontWeight.SemiBold)
                }
            }
        )

        if (members.isEmpty()) {
            // 空状态引导
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(AppSpacing.xl),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppRadius.card),
                    color = AppColors.CardBg,
                    border = BorderStroke(1.dp, AppColors.Line)
                ) {
                    Column(
                        modifier = Modifier.padding(AppSpacing.xxl),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(AppColors.PrimaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Outlined.Groups,
                                contentDescription = null,
                                tint = AppColors.Primary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Text("团队通讯录还是空的", style = AppType.h2, color = AppColors.Ink)
                        Text(
                            text = "把经常协同把关的编辑、指导老师与负责人加入通讯录，送审与转交时可直接一键点选。",
                            style = AppType.meta,
                            color = AppColors.InkSoft,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(AppSpacing.xs))
                        Button(
                            onClick = { showAddSheet = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                            shape = RoundedCornerShape(AppRadius.btn),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AppColors.Primary,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Outlined.PersonAddAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "添加第一位团队成员",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = AppSpacing.lg,
                    end = AppSpacing.lg,
                    top = AppSpacing.md,
                    bottom = 48.dp
                ),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
            ) {
                // 页内搜索框
                item(key = "search-bar") {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = AppSpacing.xs),
                        placeholder = { Text("搜索姓名、账号、部门或职务") },
                        leadingIcon = {
                            Icon(Icons.Outlined.Search, contentDescription = null, tint = AppColors.InkFaint)
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Outlined.Clear, contentDescription = "清空", tint = AppColors.InkFaint)
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(AppRadius.btn),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AppColors.Primary,
                            unfocusedBorderColor = AppColors.Line,
                            focusedContainerColor = AppColors.CardBg,
                            unfocusedContainerColor = AppColors.CardBg
                        )
                    )
                }

                if (filtered.isEmpty()) {
                    item(key = "no-match") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(AppRadius.card),
                            color = AppColors.CardBg,
                            border = BorderStroke(1.dp, AppColors.Line)
                        ) {
                            Column(
                                modifier = Modifier.padding(AppSpacing.xl),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                            ) {
                                Text(
                                    text = "通讯录中未找到「${searchQuery.trim()}」",
                                    style = AppType.rowTitle,
                                    color = AppColors.Ink
                                )
                                Text(
                                    text = "可直接从组织目录添加或为其创建新成员账号",
                                    style = AppType.meta,
                                    color = AppColors.InkSoft
                                )
                                Spacer(Modifier.height(AppSpacing.xs))
                                OutlinedButton(
                                    onClick = { showAddSheet = true },
                                    shape = RoundedCornerShape(AppRadius.btn),
                                    border = BorderStroke(1.dp, AppColors.Primary.copy(alpha = 0.35f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Primary)
                                ) {
                                    Icon(Icons.Outlined.PersonAddAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("添加新成员")
                                }
                            }
                        }
                    }
                } else {
                    items(filtered, key = { it.id }) { member ->
                        val isSelf = state.isCurrentUser(member.name, member.account)
                        TeamMemberCard(
                            member = member,
                            isSelf = isSelf,
                            onSwitchPerspective = if (state.connected) null else {
                                {
                                    val targetIdentity = state.switchableIdentities.firstOrNull {
                                        it.name == member.name || it.account.equals(member.account, ignoreCase = true)
                                    } ?: SwitchableIdentity(
                                        id = member.id,
                                        role = member.role,
                                        name = member.name,
                                        account = member.account,
                                        department = member.department,
                                        title = member.title,
                                        duty = member.deptAndTitle.ifBlank { member.role.duty },
                                        initial = member.initial,
                                        teamMember = member
                                    )
                                    vm.switchToIdentity(targetIdentity) {
                                        onSwitchedToMember()
                                    }
                                }
                            },
                            onRequestRemove = { pendingRemove = member }
                        )
                    }
                }
            }
        }
    }

    if (showAddSheet) {
        AddTeamMemberSheet(
            vm = vm,
            onDismiss = { showAddSheet = false }
        )
    }

    pendingRemove?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            containerColor = AppColors.CardBg,
            title = { Text("移除成员「${target.name}」？") },
            text = {
                Text(
                    "仅从后续选人列表移除，不影响历史审核记录与已签发稿件的署名归档。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AppColors.InkSoft
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingRemove = null
                        vm.removeTeamMember(target.id)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.Danger,
                        contentColor = Color.White
                    )
                ) {
                    Text("确认移除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemove = null }) {
                    Text("取消", color = AppColors.InkSoft)
                }
            }
        )
    }
}

@Composable
private fun TeamMemberCard(
    member: TeamMember,
    isSelf: Boolean,
    onSwitchPerspective: (() -> Unit)?,
    onRequestRemove: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val (badgeBg, badgeFg) = when (member.role) {
        Role.FINAL -> AppColors.AiBg to AppColors.Ai
        Role.REVIEW_L2 -> AppColors.WarnBg to AppColors.Warn
        Role.WRITER -> AppColors.SuccessBg to AppColors.Success
        Role.REVIEW_L1 -> AppColors.PrimaryContainer to AppColors.Primary
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppRadius.inner),
        color = AppColors.CardBg,
        border = BorderStroke(1.dp, if (isSelf) AppColors.Primary.copy(alpha = 0.25f) else AppColors.Line)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(badgeBg),
                contentAlignment = Alignment.Center
            ) {
                Text(member.initial, style = AppType.rowTitle, color = badgeFg)
            }

            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = member.name,
                        style = AppType.rowTitle,
                        color = AppColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Tag(member.role.label, badgeBg, badgeFg)
                    if (isSelf) {
                        Tag("当前身份", AppColors.PrimaryContainer, AppColors.Primary)
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "@${member.account}",
                    style = AppType.ledger,
                    color = AppColors.InkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (member.deptAndTitle.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = member.deptAndTitle,
                        style = AppType.meta,
                        color = AppColors.InkSoft,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "成员操作", tint = AppColors.InkSoft)
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                    containerColor = AppColors.CardBg
                ) {
                    if (!isSelf) {
                        if (onSwitchPerspective != null) DropdownMenuItem(
                            text = { Text("切换为 ${member.name} 的视角") },
                            leadingIcon = {
                                Icon(Icons.Outlined.SwitchAccount, contentDescription = null, tint = AppColors.Primary)
                            },
                            onClick = {
                                menuExpanded = false
                                onSwitchPerspective()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("移除成员", color = AppColors.Danger) },
                            leadingIcon = {
                                Icon(Icons.Outlined.PersonRemove, contentDescription = null, tint = AppColors.Danger)
                            },
                            onClick = {
                                menuExpanded = false
                                onRequestRemove()
                            }
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text("当前登录本人（不可移除）", color = AppColors.InkFaint) },
                            enabled = false,
                            onClick = { menuExpanded = false }
                        )
                    }
                }
            }
        }
    }
}
