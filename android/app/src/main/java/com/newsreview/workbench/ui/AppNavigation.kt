package com.newsreview.workbench.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.newsreview.workbench.WorkbenchViewModel
import com.newsreview.workbench.ui.screens.AiReportScreen
import com.newsreview.workbench.ui.screens.ArticleDetailScreen
import com.newsreview.workbench.ui.screens.EditScreen
import com.newsreview.workbench.ui.screens.HomeScreen
import com.newsreview.workbench.ui.screens.LibraryScreen
import com.newsreview.workbench.ui.screens.LoginScreen
import com.newsreview.workbench.ui.screens.MaterialsScreen
import com.newsreview.workbench.ui.screens.MissingArticleScreen
import com.newsreview.workbench.ui.screens.PickReviewerScreen
import com.newsreview.workbench.ui.screens.ProfileScreen
import com.newsreview.workbench.ui.screens.TodoScreen
import com.newsreview.workbench.ui.components.PillNav
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion

/*
 * 两种页面切换，全站只用这两种：
 *  shell —— 平级切换（登录 ↔ 首页、切换身份）。淡入 + 轻微放大，看不出方向。
 *  push  —— 有从属关系（首页 → 详情 → 编辑）。新页从右边滑进来，返回时原路滑回去，
 *          这样"我从哪来、退到哪去"一眼能看出来。
 */
private val shellEnter: EnterTransition =
    fadeIn(tween(AppMotion.medium)) + scaleIn(tween(AppMotion.medium), initialScale = 0.97f)
private val shellExit: ExitTransition = fadeOut(tween(AppMotion.instant))
private val pushEnter: EnterTransition =
    slideInHorizontally(tween(AppMotion.medium, easing = AppMotion.emphasized)) { it / AppMotion.slideFraction } +
        fadeIn(tween(AppMotion.fast))
private val pushExit: ExitTransition =
    slideOutHorizontally(tween(AppMotion.medium, easing = AppMotion.emphasized)) { -it / (AppMotion.slideFraction * 2) } +
        fadeOut(tween(AppMotion.instant))
private val popEnter: EnterTransition =
    slideInHorizontally(tween(AppMotion.medium, easing = AppMotion.emphasized)) { -it / (AppMotion.slideFraction * 2) } +
        fadeIn(tween(AppMotion.fast))
private val popExit: ExitTransition =
    slideOutHorizontally(tween(AppMotion.medium, easing = AppMotion.emphasized)) { it / AppMotion.slideFraction } +
        fadeOut(tween(AppMotion.instant))

/** 详情类页面统一走 push 动效，别在每个 composable 里重复写一遍。 */
private fun NavGraphBuilder.detailScreen(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    content: @Composable (NavBackStackEntry) -> Unit
) {
    composable(
        route = route,
        arguments = arguments,
        enterTransition = { pushEnter },
        exitTransition = { pushExit },
        popEnterTransition = { popEnter },
        popExitTransition = { popExit },
        content = { entry -> content(entry) }
    )
}

/** 路由表。稿件相关页面都用稿件 id 做参数，返回时不丢上下文。 */
object Routes {
    const val ARG_ARTICLE_ID = "articleId"
    const val ARG_PARAGRAPH = "paragraph"
    const val ARG_SCOPE = "scope"
    const val ARG_STATUS = "status"

    const val HOME = "home"
    const val MINE = "mine"
    const val LIBRARY = "library"
    const val MATERIALS = "materials"
    const val TODO = "todo?$ARG_SCOPE={$ARG_SCOPE}&$ARG_STATUS={$ARG_STATUS}"
    const val ARTICLE = "article/{$ARG_ARTICLE_ID}?paragraph={$ARG_PARAGRAPH}"
    const val AI = "ai/{$ARG_ARTICLE_ID}"
    const val EDIT = "edit/{$ARG_ARTICLE_ID}"
    const val PICK_REVIEWER = "pick/{$ARG_ARTICLE_ID}"

    /** 列表页的范围档：0 待我处理 / 1 我发起的 / 2 全部。首页三张计数卡各自对应一个。 */
    const val SCOPE_TODO = 0
    const val SCOPE_MINE = 1
    const val SCOPE_ALL = 2

    /** 稿件列表的入口带两个可选参数：进哪一档范围、落在哪个状态筛选（0 = 全部）。 */
    fun todo(scope: Int = SCOPE_TODO, status: Int = 0) = "todo?$ARG_SCOPE=$scope&$ARG_STATUS=$status"
    fun article(id: String, paragraph: Int = -1) = "article/$id?paragraph=$paragraph"
    fun ai(id: String) = "ai/$id"
    fun edit(id: String) = "edit/$id"
    fun pickReviewer(id: String) = "pick/$id"
}

/** 底部胶囊导航只在"正常业务页"出现；详情 / 编辑 / 选人 / AI 报告这些沉浸页不挂。 */
private val NAV_BAR_ROUTES = setOf(Routes.HOME, Routes.TODO, Routes.LIBRARY, Routes.MINE)

/**
 * 界面外壳。只做三件事：全局 Snackbar、导航图、把 ViewModel 交给各页面。
 * 状态栏 / 导航栏的内边距交给各页面的 TopAppBar 与底部操作条自己处理，
 * 所以这里的 Scaffold 不占任何窗口内边距。
 *
 * 进入页（登录）**不在导航图里**：没登录就直接画进入页，登录后才建 NavHost。
 * 之前把登录当成图里的一站（起点），出现过"底部点工作台却回到进入页""点我发起的却落在待我处理"
 * 这类乱跳 —— 根因是 login 一直压在返回栈底部，和 saveState / restoreState 互相打架。
 */
@Composable
fun WorkbenchApp(vm: WorkbenchViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.notice) {
        val notice = state.notice
        if (notice != null) {
            snackbarHostState.showSnackbar(notice)
            vm.consumeNotice()
        }
    }

    if (state.role == null) {
        LoginScreen(
            vm = vm,
            onEnter = { role -> vm.login(role) },
            onServerEnter = { role, address, password ->
                vm.loginServer(role, address, password) {}
            }
        )
        return
    }

    Scaffold(
        containerColor = AppColors.PageBg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            // 全局只在这里挂一次底部导航；任何页面都不再自己画一条。
            val entry by navController.currentBackStackEntryAsState()
            val route = entry?.destination?.route
            if (route in NAV_BAR_ROUTES) {
                val currentKey = when (route) {
                    Routes.TODO -> "todo"
                    Routes.LIBRARY -> "library"
                    Routes.MINE -> "mine"
                    else -> "home"
                }
                PillNav(
                    selected = currentKey,
                    onSelect = { key ->
                        val target = when (key) {
                            "todo" -> Routes.todo()
                            "library" -> Routes.LIBRARY
                            "mine" -> Routes.MINE
                            else -> Routes.HOME
                        }
                        // 只在真的换了 tab 时才导航：否则点"稿件"会带着默认参数重建当前列表，把筛选重置掉。
                        if (key != currentKey) {
                            navController.switchTab(target)
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Box {
            NavHost(
                navController = navController,
                startDestination = Routes.HOME,
                modifier = Modifier.padding(innerPadding)
            ) {
                composable(
                    route = Routes.HOME,
                    enterTransition = { shellEnter },
                    exitTransition = { shellExit },
                    popEnterTransition = { shellEnter },
                    popExitTransition = { shellExit }
                ) {
                    HomeScreen(
                        vm = vm,
                        onOpenArticle = { id -> vm.openArticle(id) { navController.navigate(Routes.article(id)) } },
                        onOpenTodo = { scope, status -> navController.switchTab(Routes.todo(scope, status)) },
                        onOpenAi = { id -> navController.navigate(Routes.ai(id)) },
                        onOpenFlow = { id -> navController.navigate(Routes.article(id)) },
                        onOpenProfile = { navController.navigate(Routes.MINE) }
                    )
                }

                detailScreen(Routes.LIBRARY) { entry ->
                    LibraryScreen(vm = vm, onBack = { navController.popScreen(entry) })
                }

                composable(
                    route = Routes.MINE,
                    enterTransition = { shellEnter },
                    exitTransition = { shellExit },
                    popEnterTransition = { shellEnter },
                    popExitTransition = { shellExit }
                ) {
                    ProfileScreen(
                        vm = vm,
                        // 登录页不在图里：logout 清掉会话，外壳自然切回进入页，返回栈一起消失。
                        onLogout = { vm.logout() }
                    )
                }

                detailScreen(Routes.MATERIALS) { entry ->
                    MaterialsScreen(vm = vm, onBack = { navController.popScreen(entry) })
                }

                detailScreen(
                    route = Routes.TODO,
                    arguments = listOf(
                        navArgument(Routes.ARG_SCOPE) {
                            type = NavType.IntType
                            defaultValue = Routes.SCOPE_TODO
                        },
                        navArgument(Routes.ARG_STATUS) {
                            type = NavType.IntType
                            defaultValue = 0
                        }
                    )
                ) { entry ->
                    TodoScreen(
                        vm = vm,
                        initialScope = entry.arguments?.getInt(Routes.ARG_SCOPE) ?: Routes.SCOPE_TODO,
                        initialStatus = entry.arguments?.getInt(Routes.ARG_STATUS) ?: 0,
                        onOpenArticle = { id -> vm.openArticle(id) { navController.navigate(Routes.article(id)) } },
                        onOpenEdit = { id -> navController.navigate(Routes.edit(id)) }
                    )
                }

                detailScreen(
                    route = Routes.ARTICLE,
                    arguments = listOf(
                        navArgument(Routes.ARG_ARTICLE_ID) { type = NavType.StringType },
                        navArgument(Routes.ARG_PARAGRAPH) {
                            type = NavType.IntType
                            defaultValue = -1
                        }
                    )
                ) { entry ->
                    val id = entry.arguments?.getString(Routes.ARG_ARTICLE_ID).orEmpty()
                    if (state.article(id) == null) {
                        MissingArticleScreen(onBack = { navController.popScreen(entry) })
                    } else {
                        ArticleDetailScreen(
                            vm = vm,
                            articleId = id,
                            onBack = { navController.popScreen(entry) },
                            onOpenAi = { navController.navigate(Routes.ai(id)) },
                            onEdit = { navController.navigate(Routes.edit(id)) },
                            onPickReviewer = { navController.navigate(Routes.pickReviewer(id)) },
                            onOpenTodo = { navController.navigate(Routes.todo()) },
                            onOpenLibrary = { navController.navigate(Routes.LIBRARY) },
                            initialParagraph = entry.arguments?.getInt(Routes.ARG_PARAGRAPH) ?: -1
                        )
                    }
                }

                detailScreen(
                    route = Routes.AI,
                    arguments = listOf(navArgument(Routes.ARG_ARTICLE_ID) { type = NavType.StringType })
                ) { entry ->
                    val id = entry.arguments?.getString(Routes.ARG_ARTICLE_ID).orEmpty()
                    AiReportScreen(
                        vm = vm,
                        articleId = id,
                        onBack = { navController.popScreen(entry) },
                        onOpenArticle = { navController.navigate(Routes.article(id)) },
                        onJump = { paragraph ->
                            // 不复用 navigate + popUpTo(HOME)：那会重建详情页、丢掉长文滚动位置。
                            // 改成记一个待处理跳转，退回详情页时由它消费。
                            vm.requestParagraphJump(id, paragraph)
                            navController.popBackStack()
                        },
                        onOpenMaterials = { navController.navigate(Routes.MATERIALS) }
                    )
                }

                detailScreen(
                    route = Routes.EDIT,
                    arguments = listOf(navArgument(Routes.ARG_ARTICLE_ID) { type = NavType.StringType })
                ) { entry ->
                    val id = entry.arguments?.getString(Routes.ARG_ARTICLE_ID).orEmpty()
                    EditScreen(
                        vm = vm,
                        articleId = id,
                        onBack = { navController.popScreen(entry) },
                        onPickReviewer = { navController.navigate(Routes.pickReviewer(id)) }
                    )
                }

                detailScreen(
                    route = Routes.PICK_REVIEWER,
                    arguments = listOf(navArgument(Routes.ARG_ARTICLE_ID) { type = NavType.StringType })
                ) { entry ->
                    val id = entry.arguments?.getString(Routes.ARG_ARTICLE_ID).orEmpty()
                    PickReviewerScreen(
                        vm = vm,
                        articleId = id,
                        onBack = { navController.popScreen(entry) },
                        onSent = {
                            navController.navigate(Routes.article(id)) {
                                popUpTo(Routes.HOME)
                            }
                        }
                    )
                }
            }
            // 加载条用进出场动画，而不是硬切 —— 硬切会让人以为页面闪了一下。
            AnimatedVisibility(
                visible = state.busy,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = fadeIn(tween(AppMotion.fast)) + expandVertically(tween(AppMotion.fast)),
                exit = fadeOut(tween(AppMotion.medium)) + shrinkVertically(tween(AppMotion.medium))
            ) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}

private fun NavHostController.popScreen(entry: NavBackStackEntry) {
    // A screen leaving during an animation can still receive a second tap.
    if (currentBackStackEntry === entry && previousBackStackEntry != null) {
        popBackStack()
    }
}

/**
 * 切换底部 tab（工作台 / 稿件 / 词库 / 我的）。
 *
 * 这里**故意不用** `saveState + restoreState`，尽管那是到处能抄到的写法。
 * 原因在 NavController 内部：`popUpTo(start) { saveState = true }` 会把被弹出的那摞页面
 * 顺手登记到 **start destination（工作台）** 的 id 下（executePopOperations，非 inclusive 分支）。
 * 于是"从稿件点工作台"会去查工作台的存档，查到刚被弹掉的稿件页 —— 人就被送回稿件列表，
 * 看起来像"点了没反应 / 乱跳"。每点一次 tab 就重演一次。
 *
 * 换成 popUpTo(起点, inclusive = false) + launchSingleTop：回到起点再 push 目标页，
 * 同 tab 复用、不同 tab 只留一份实例，去哪个 tab 就落在哪个 tab，行为一眼可预期。
 */
private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(Routes.HOME) { inclusive = false }
        launchSingleTop = true
    }
}

