package com.newsreview.workbench.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.domain.model.AddTeamMemberPayload
import com.newsreview.workbench.domain.model.DirectoryUser
import com.newsreview.workbench.domain.model.Role
import com.newsreview.workbench.domain.model.TeamMember
import com.newsreview.workbench.ui.Hairline
import com.newsreview.workbench.ui.Tag
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppRadius
import com.newsreview.workbench.ui.theme.AppSpacing
import com.newsreview.workbench.ui.theme.AppType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * 「添加团队成员」共用底部弹窗组件（单向直加，无需对方同意）。
 *
 * 复用于三处入口：
 * 1. 首页快捷入口「添加团队成员」
 * 2. 我的 → 团队通讯录右上角「+ 添加成员」与空态引导
 * 3. 送审 / 转交选人页「+ 添加新成员」现场补加闭环
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTeamMemberSheet(
    vm: WorkbenchViewModel,
    onDismiss: () -> Unit,
    onMemberAdded: (TeamMember) -> Unit = {},
    closeAfterAdd: Boolean = false
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val searchFocusRequester = remember { FocusRequester() }

    var query by remember { mutableStateOf("") }
    var manualCreateExpanded by remember { mutableStateOf(false) }
    var inlineFeedback by remember { mutableStateOf<String?>(null) }
    var formError by remember { mutableStateOf<String?>(null) }

    // 新建成员账号表单状态
    var newName by remember { mutableStateOf("") }
    var newAccount by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var newDepartment by remember { mutableStateOf("") }
    var newTitle by remember { mutableStateOf("") }
    var newRole by remember { mutableStateOf(Role.REVIEW_L1) }

    // 打开弹窗后自动聚焦搜索框
    LaunchedEffect(Unit) {
        delay(120)
        runCatching { searchFocusRequester.requestFocus() }
    }

    // 弹层内轻提示自动消失（因 ModalBottomSheet 位于独立窗口，内联轻提示确保始终清晰可见）
    LaunchedEffect(inlineFeedback) {
        if (inlineFeedback != null) {
            delay(2200)
            inlineFeedback = null
        }
    }

    val keyword = query.trim()
    var searchedKeyword by remember(state.currentMemberId, state.connected) { mutableStateOf<String?>(null) }
    var directoryUsers by remember(state.currentMemberId, state.connected) { mutableStateOf(emptyList<DirectoryUser>()) }
    var searchError by remember(state.currentMemberId, state.connected) { mutableStateOf<String?>(null) }
    LaunchedEffect(keyword, state.currentMemberId, state.connected) {
        searchedKeyword = null
        searchError = null
        if (state.connected && keyword.isNotEmpty()) delay(250)
        try {
            directoryUsers = vm.searchDirectoryUsers(keyword)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            directoryUsers = emptyList()
            searchError = error.message ?: "搜索团队成员失败"
        }
        searchedKeyword = keyword
    }
    val candidates = remember(searchedKeyword, keyword, directoryUsers, state.teamMembers) {
        val raw = if (searchedKeyword == keyword) directoryUsers else emptyList()
        val memberIds = state.teamMembers.map { it.id }.toSet()
        val memberAccounts = state.teamMembers.map { it.account.lowercase() }.toSet()
        // 未添加的同事优先排在前面，便于一目了然直接添加
        raw.sortedBy { u ->
            when {
                state.isCurrentUser(u.name, u.account) -> 2
                u.id in memberIds || u.account.lowercase() in memberAccounts -> 1
                else -> 0
            }
        }
    }

    val noSearchMatch = keyword.isNotEmpty() && searchedKeyword == keyword && searchError == null && candidates.isEmpty()
    val showCreateForm = manualCreateExpanded || noSearchMatch

    // 搜不到人自动展开表单时，智能预填姓名或账号
    LaunchedEffect(noSearchMatch, query) {
        if (noSearchMatch) {
            val q = query.trim()
            val looksLikeAccount = q.all { it.isLetterOrDigit() || it in "._-@" } && q.any { it.isLetterOrDigit() }
            if (looksLikeAccount && newAccount.isBlank()) {
                newAccount = q
            } else if (!looksLikeAccount && newName.isBlank()) {
                newName = q
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = AppColors.CardBg,
        shape = RoundedCornerShape(topStart = AppRadius.sheet, topEnd = AppRadius.sheet)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            // 顶部标题栏
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("添加团队成员", style = AppType.h2, color = AppColors.Ink)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "搜索已有账号单向直加，无需对方同意；搜不到可直接建新号",
                        style = AppType.meta,
                        color = AppColors.InkSoft
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭", tint = AppColors.InkSoft)
                }
            }

            // 弹窗内实时轻提示条
            AnimatedVisibility(
                visible = inlineFeedback != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppRadius.btn),
                    color = AppColors.SuccessBg,
                    border = BorderStroke(1.dp, AppColors.Success.copy(alpha = 0.25f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                    ) {
                        Icon(
                            Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = AppColors.Success,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = inlineFeedback.orEmpty(),
                            style = AppType.meta,
                            color = AppColors.Success,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 自动聚焦搜索输入框
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    formError = null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(searchFocusRequester),
                placeholder = { Text("输入姓名、账号/手机号或部门检索") },
                leadingIcon = {
                    Icon(Icons.Outlined.Search, contentDescription = null, tint = AppColors.InkFaint)
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Outlined.Clear, contentDescription = "清空", tint = AppColors.InkFaint)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(AppRadius.btn),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AppColors.Primary,
                    unfocusedBorderColor = AppColors.Line,
                    focusedContainerColor = AppColors.Surface2,
                    unfocusedContainerColor = AppColors.Surface2
                )
            )

            // 候选用户实时检索列表
            if (searchedKeyword == keyword && searchError != null) {
                Text(searchError.orEmpty(), style = AppType.meta, color = AppColors.Danger)
            }
            if (candidates.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                    Text(
                        text = if (query.isBlank()) "组织成员目录（点右侧「添加」立即加入）" else "匹配到 ${candidates.size} 位用户",
                        style = AppType.cardLabel,
                        color = AppColors.InkFaint
                    )
                    candidates.forEach { user ->
                        val isSelf = state.isCurrentUser(user.name, user.account)
                        val isAdded = state.teamMembers.any {
                            it.id == user.id || it.account.equals(user.account, ignoreCase = true)
                        }
                        DirectoryCandidateRow(
                            user = user,
                            isSelf = isSelf,
                            isAdded = isAdded,
                            onAdd = {
                                vm.addTeamMember(
                                    AddTeamMemberPayload(
                                        userId = user.id,
                                        name = user.name,
                                        account = user.account,
                                        department = user.department,
                                        title = user.title,
                                        role = user.role
                                    )
                                ) { result ->
                                    result.onFailure { inlineFeedback = it.message ?: "添加成员失败" }
                                    result.onSuccess { added ->
                                        inlineFeedback = "已加入团队通讯录"
                                        onMemberAdded(added)
                                        if (closeAfterAdd) {
                                            onDismiss()
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            } else if (noSearchMatch) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppRadius.inner),
                    color = AppColors.NoteBg,
                    border = BorderStroke(1.dp, AppColors.Line)
                ) {
                    Row(
                        modifier = Modifier.padding(AppSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                    ) {
                        Icon(
                            Icons.Outlined.PersonSearch,
                            contentDescription = null,
                            tint = AppColors.Primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "未找到「${query.trim()}」对应的已有账号",
                                style = AppType.rowTitle,
                                color = AppColors.Ink
                            )
                            Text(
                                text = "可直接在下方为其创建新成员账号并自动加入团队通讯录",
                                style = AppType.meta,
                                color = AppColors.InkSoft
                            )
                        }
                    }
                }
            }

            // 底部自然承接：展开 / 收起「+ 创建新成员账号」表单
            Hairline()
            if (!showCreateForm) {
                OutlinedButton(
                    onClick = {
                        manualCreateExpanded = true
                        formError = null
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp),
                    shape = RoundedCornerShape(AppRadius.btn),
                    border = BorderStroke(1.dp, AppColors.Primary.copy(alpha = 0.35f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AppColors.Primary)
                ) {
                    Icon(Icons.Outlined.PersonAddAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("+ 创建新成员账号", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(AppRadius.inner),
                    color = AppColors.Surface2,
                    border = BorderStroke(1.dp, AppColors.Primary.copy(alpha = 0.25f))
                ) {
                    Column(
                        modifier = Modifier.padding(AppSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.PersonAddAlt,
                                contentDescription = null,
                                tint = AppColors.Primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "创建新成员账号",
                                style = AppType.rowTitle,
                                color = AppColors.Ink,
                                modifier = Modifier.weight(1f)
                            )
                            if (!noSearchMatch) {
                                TextButton(
                                    onClick = {
                                        manualCreateExpanded = false
                                        formError = null
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text("收起", style = AppType.meta, color = AppColors.InkSoft)
                                }
                            }
                        }

                        OutlinedTextField(
                            value = newName,
                            onValueChange = {
                                newName = it
                                formError = null
                            },
                            label = { Text("姓名 *") },
                            placeholder = { Text("例如：陈默") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(AppRadius.btn)
                        )

                        OutlinedTextField(
                            value = newAccount,
                            onValueChange = {
                                newAccount = it
                                formError = null
                            },
                            label = { Text("账号 / 手机号 *") },
                            placeholder = { Text("例如：chenmo 或 13800138000") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(AppRadius.btn)
                        )

                        OutlinedTextField(
                            value = newPassword,
                            onValueChange = {
                                newPassword = it
                                formError = null
                            },
                            label = { Text("初始密码 *") },
                            placeholder = { Text("至少 4 位，供成员首次登录") },
                            singleLine = true,
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (passwordVisible) "隐藏密码" else "显示密码",
                                        tint = AppColors.InkFaint
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(AppRadius.btn)
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                            OutlinedTextField(
                                value = newDepartment,
                                onValueChange = {
                                    newDepartment = it
                                    formError = null
                                },
                                label = { Text("部门") },
                                placeholder = { Text("如：本校宣传部") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(AppRadius.btn)
                            )
                            OutlinedTextField(
                                value = newTitle,
                                onValueChange = {
                                    newTitle = it
                                    formError = null
                                },
                                label = { Text("职务") },
                                placeholder = { Text("如：审校编辑") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(AppRadius.btn)
                            )
                        }

                        // 本地演示角色可选。联机账号由后端赋予审稿权限。
                        if (!state.connected) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("默认协作角色", style = AppType.cardLabel, color = AppColors.InkFaint)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(Role.REVIEW_L1, Role.REVIEW_L2, Role.FINAL, Role.WRITER).forEach { r ->
                                    val picked = r == newRole
                                    Surface(
                                        onClick = { newRole = r },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(AppRadius.chip),
                                        color = if (picked) AppColors.PrimaryContainer else AppColors.CardBg,
                                        border = BorderStroke(
                                            1.dp,
                                            if (picked) AppColors.Primary else AppColors.Line
                                        )
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 7.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = r.label,
                                                style = AppType.pill,
                                                color = if (picked) AppColors.Primary else AppColors.InkSoft,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        formError?.let { err ->
                            Text(err, style = AppType.meta, color = AppColors.Danger)
                        }

                        Button(
                            onClick = {
                                val cleanName = newName.trim()
                                val cleanAcc = newAccount.trim()
                                val cleanPwd = if (state.connected) newPassword else newPassword.trim()
                                val minimum = if (state.connected) 8 else 4
                                when {
                                    cleanName.isEmpty() -> formError = "请填写成员姓名"
                                    cleanAcc.isEmpty() -> formError = "请填写账号或手机号"
                                    cleanPwd.length < minimum -> formError = "初始密码请至少输入 $minimum 位"
                                    else -> {
                                        vm.addTeamMember(
                                            AddTeamMemberPayload(
                                                userId = null,
                                                name = cleanName,
                                                account = cleanAcc,
                                                initialPassword = cleanPwd,
                                                department = newDepartment.trim().ifBlank { "本校宣传部" },
                                                title = newTitle.trim().ifBlank { newRole.label },
                                                role = newRole
                                            )
                                        ) { result ->
                                            result.onSuccess { created ->
                                                inlineFeedback = "已创建账号并加入团队通讯录"
                                                newName = ""
                                                newAccount = ""
                                                newPassword = ""
                                                newDepartment = ""
                                                newTitle = ""
                                                manualCreateExpanded = false
                                                query = ""
                                                onMemberAdded(created)
                                                if (closeAfterAdd) {
                                                    onDismiss()
                                                }
                                            }.onFailure { err ->
                                                formError = err.message ?: "创建失败，请检查输入"
                                            }
                                        }
                                    }
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                            shape = RoundedCornerShape(AppRadius.btn),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AppColors.Primary,
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "创建并加入团队通讯录",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(AppSpacing.md))
        }
    }
}

@Composable
private fun DirectoryCandidateRow(
    user: DirectoryUser,
    isSelf: Boolean,
    isAdded: Boolean,
    onAdd: () -> Unit
) {
    val locked = isSelf || isAdded
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(AppRadius.inner),
        color = if (locked) AppColors.Surface2 else AppColors.CardBg,
        border = BorderStroke(1.dp, AppColors.Line)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (locked) AppColors.SurfaceSunken else AppColors.PrimaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = user.initial,
                    style = AppType.rowTitle,
                    color = if (locked) AppColors.InkSoft else AppColors.Primary
                )
            }

            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = user.name,
                        style = AppType.rowTitle,
                        color = if (locked) AppColors.InkSoft else AppColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Tag(user.role.label, AppColors.SurfaceSunken, AppColors.InkSoft)
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "@${user.account} · ${user.deptAndTitle.ifBlank { user.role.label }}",
                    style = AppType.ledger,
                    color = AppColors.InkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            when {
                isSelf -> {
                    Surface(
                        shape = RoundedCornerShape(AppRadius.chip),
                        color = AppColors.SurfaceSunken
                    ) {
                        Text(
                            text = "本人",
                            style = AppType.pill,
                            color = AppColors.InkFaint,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }
                isAdded -> {
                    Surface(
                        shape = RoundedCornerShape(AppRadius.chip),
                        color = AppColors.SurfaceSunken
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Outlined.Check,
                                contentDescription = null,
                                tint = AppColors.InkFaint,
                                modifier = Modifier.size(14.dp)
                            )
                            Text("已添加", style = AppType.pill, color = AppColors.InkFaint)
                        }
                    }
                }
                else -> {
                    Button(
                        onClick = onAdd,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier.height(34.dp),
                        shape = RoundedCornerShape(AppRadius.chip),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AppColors.Primary,
                            contentColor = Color.White
                        )
                    ) {
                        Text("添加", style = AppType.pill, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
