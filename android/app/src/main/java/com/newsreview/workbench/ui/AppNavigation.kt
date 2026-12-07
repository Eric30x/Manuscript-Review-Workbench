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

    const val LOGIN = "login"
    const val HOME = "home"
    const val MINE = "mine"
    const val LIBRARY = "library"
    const val MATERIALS = "materials"
    const val TODO = "todo"
    const val ARTICLE = "article/{$ARG_ARTICLE_ID}?paragraph={$ARG_PARAGRAPH}"
    const val AI = "ai/{$ARG_ARTICLE_ID}"
    const val EDIT = "edit/{$ARG_ARTICLE_ID}"
    const val PICK_REVIEWER = "pick/{$ARG_ARTICLE_ID}"

    fun article(id: String, paragraph: Int = -1) = "article/$id?paragraph=$paragraph"
    fun ai(id: String) = "ai/$id"
    fun edit(id: String) = "edit/$id"
    fun pickReviewer(id: String) = "pick/$id"
}

/** 底部胶囊导航只在"正常业务页"出现；详情 / 编辑 / 选人 / AI 报告 / 登录这些沉浸页不挂。 */
private val NAV_BAR_ROUTES = setOf(Routes.HOME, Routes.TODO, Routes.LIBRARY, Routes.MINE)

/**
 * 界面外壳。只做三件事：全局 Snackbar、导航图、把 ViewModel 交给各页面。
 * 状态栏 / 导航栏的内边距交给各页面的 TopAppBar 与底部操作条自己处理，
 * 所以这里的 Scaffold 不占任何窗口内边距。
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

    Scaffold(
        containerColor = AppColors.PageBg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            // 全局只在这里挂一次底部导航；任何页面都不再自己画一条。
            val entry by navController.currentBackStackEntryAsState()
            val route = entry?.destination?.route
            if (route in NAV_BAR_ROUTES) {
                PillNav(
                    selected = when (route) {
                        Routes.TODO -> "todo"
                        Routes.LIBRARY -> "library"
                        Routes.MINE -> "mine"
                        else -> "home"
                    },
                    onSelect = { key ->
                        val target = when (key) {
                            "todo" -> Routes.TODO
                            "library" -> Routes.LIBRARY
                            "mine" -> Routes.MINE
                            else -> Routes.HOME
                        }
                        if (target != route) {
                            navController.navigate(target) {
                                popUpTo(Routes.HOME) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Box {
            NavHost(
                navController = navController,
                startDestination = Routes.LOGIN,
                modifier = Modifier.padding(innerPadding)
            ) {
                composable(
                    route = Routes.LOGIN,
                    enterTransition = { shellEnter },
                    exitTransition = { shellExit },
                    popEnterTransition = { shellEnter },
                    popExitTransition = { shellExit }
                ) {
                    fun enterHome() {
                        navController.navigate(Routes.HOME) {
                            popUpTo(Routes.LOGIN) { inclusive = true }
                        }
                    }
                    LoginScreen(
                        vm = vm,
                        onEnter = { role ->
                            vm.login(role)
                            enterHome()
                        },
                        onServerEnter = { role, address, password ->
                            vm.loginServer(role, address, password, ::enterHome)
                        }
                    )
                }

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
                        onOpenTodo = { navController.navigate(Routes.TODO) },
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
                        onLogout = {
                            vm.logout()
                            navController.navigate(Routes.LOGIN) {
                                popUpTo(Routes.HOME) { inclusive = true }
                            }
                        }
                    )
                }

                detailScreen(Routes.MATERIALS) { entry ->
                    MaterialsScreen(vm = vm, onBack = { navController.popScreen(entry) })
                }

                detailScreen(Routes.TODO) { _ ->
                    TodoScreen(
                        vm = vm,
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
                            onOpenTodo = { navController.navigate(Routes.TODO) },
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

