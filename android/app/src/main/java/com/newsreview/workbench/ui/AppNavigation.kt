package com.newsreview.workbench.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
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
import com.newsreview.workbench.ui.components.PillNav
import com.newsreview.workbench.ui.screens.*
import com.newsreview.workbench.ui.theme.AppColors
import com.newsreview.workbench.ui.theme.AppMotion

private val shellEnter: EnterTransition =
    fadeIn(tween(AppMotion.medium)) + scaleIn(tween(AppMotion.medium), initialScale = 0.98f)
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

object Routes {
    const val ARG_ARTICLE_ID = "articleId"
    const val ARG_PARAGRAPH = "paragraph"
    const val ARG_SCOPE = "scope"
    const val ARG_STATUS = "status"
    const val ARG_SORT_RISK = "sortRisk"
    const val ARG_FROM = "fromVersion"
    const val ARG_TO = "toVersion"

    const val HOME = "home"
    const val MINE = "mine"
    const val LIBRARY = "library"
    const val MATERIALS = "materials"
    const val INBOX = "inbox"
    const val TEAM_CONTACTS = "team_contacts"
    const val TODO = "todo?$ARG_SCOPE={$ARG_SCOPE}&$ARG_STATUS={$ARG_STATUS}&$ARG_SORT_RISK={$ARG_SORT_RISK}"
    const val ARTICLE = "article/{$ARG_ARTICLE_ID}?paragraph={$ARG_PARAGRAPH}"
    const val AI = "ai/{$ARG_ARTICLE_ID}"
    const val EDIT = "edit/{$ARG_ARTICLE_ID}"
    const val PICK_REVIEWER = "pick/{$ARG_ARTICLE_ID}"
    const val DIFF = "diff/{$ARG_ARTICLE_ID}/{$ARG_FROM}/{$ARG_TO}"

    const val SCOPE_TODO = 0
    const val SCOPE_MINE = 1
    const val SCOPE_ALL = 2

    fun todo(scope: Int = SCOPE_TODO, status: Int = 0, sortByRisk: Boolean = false) =
        "todo?$ARG_SCOPE=$scope&$ARG_STATUS=$status&$ARG_SORT_RISK=$sortByRisk"
    fun article(id: String, paragraph: Int = -1) = "article/$id?paragraph=$paragraph"
    fun ai(id: String) = "ai/$id"
    fun edit(id: String) = "edit/$id"
    fun pickReviewer(id: String) = "pick/$id"
    fun diff(id: String, from: Int, to: Int) = "diff/$id/$from/$to"
}

private val NAV_BAR_ROUTES = setOf(Routes.HOME, Routes.TODO, Routes.LIBRARY, Routes.MINE)

@Composable
fun WorkbenchApp(vm: WorkbenchViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    if (state.role == null) {
        LoginScreen(
            vm = vm,
            onEnter = { role -> vm.login(role) },
            onServerEnter = { role, password, account ->
                vm.loginServer(role, password, account)
            }
        )
        return
    }

    LaunchedEffect(state.notice) {
        val notice = state.notice
        if (notice != null) {
            snackbarHostState.showSnackbar(notice)
            vm.consumeNotice()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    Scaffold(
        containerColor = if (currentRoute == Routes.HOME) AppColors.BentoPageBg else AppColors.PageBg,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            val route = currentRoute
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
                        onOpenEdit = { id -> navController.navigate(Routes.edit(id)) },
                        onOpenTodo = { scope, status, sortByRisk ->
                            navController.switchTab(Routes.todo(scope, status, sortByRisk))
                        },
                        onOpenInbox = { navController.navigate(Routes.INBOX) }
                    )
                }

                composable(
                    route = Routes.LIBRARY,
                    enterTransition = { shellEnter },
                    exitTransition = { shellExit },
                    popEnterTransition = { shellEnter },
                    popExitTransition = { shellExit }
                ) {
                    LibraryScreen(vm = vm, onBack = { navController.switchTab(Routes.HOME) })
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
                        onOpenTeamContacts = { navController.navigate(Routes.TEAM_CONTACTS) },
                        onLogout = { vm.logout() }
                    )
                }

                detailScreen(Routes.TEAM_CONTACTS) { entry ->
                    TeamContactsScreen(
                        vm = vm,
                        onBack = { navController.popScreen(entry) },
                        onSwitchedToMember = { navController.switchTab(Routes.HOME) }
                    )
                }

                detailScreen(Routes.INBOX) { entry ->
                    InboxScreen(
                        vm = vm,
                        onBack = { navController.popScreen(entry) },
                        onOpenArticle = { id -> vm.openArticle(id) { navController.navigate(Routes.article(id)) } }
                    )
                }

                detailScreen(Routes.MATERIALS) { entry ->
                    MaterialsScreen(vm = vm, onBack = { navController.popScreen(entry) })
                }

                composable(
                    route = Routes.TODO,
                    arguments = listOf(
                        navArgument(Routes.ARG_SCOPE) {
                            type = NavType.IntType
                            defaultValue = Routes.SCOPE_TODO
                        },
                        navArgument(Routes.ARG_STATUS) {
                            type = NavType.IntType
                            defaultValue = 0
                        },
                        navArgument(Routes.ARG_SORT_RISK) {
                            type = NavType.BoolType
                            defaultValue = false
                        }
                    ),
                    enterTransition = { shellEnter },
                    exitTransition = { shellExit },
                    popEnterTransition = { shellEnter },
                    popExitTransition = { shellExit }
                ) { entry ->
                    TodoScreen(
                        vm = vm,
                        initialScope = entry.arguments?.getInt(Routes.ARG_SCOPE) ?: Routes.SCOPE_TODO,
                        initialStatus = entry.arguments?.getInt(Routes.ARG_STATUS) ?: 0,
                        initialSortByRisk = entry.arguments?.getBoolean(Routes.ARG_SORT_RISK) ?: false,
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
                            onOpenDiff = { from, to -> navController.navigate(Routes.diff(id, from, to)) },
                            onOpenTodo = { navController.switchTab(Routes.todo()) },
                            onOpenLibrary = { navController.switchTab(Routes.LIBRARY) },
                            initialParagraph = entry.arguments?.getInt(Routes.ARG_PARAGRAPH) ?: -1
                        )
                    }
                }

                detailScreen(
                    route = Routes.DIFF,
                    arguments = listOf(
                        navArgument(Routes.ARG_ARTICLE_ID) { type = NavType.StringType },
                        navArgument(Routes.ARG_FROM) { type = NavType.IntType },
                        navArgument(Routes.ARG_TO) { type = NavType.IntType }
                    )
                ) { entry ->
                    val id = entry.arguments?.getString(Routes.ARG_ARTICLE_ID).orEmpty()
                    val from = entry.arguments?.getInt(Routes.ARG_FROM) ?: 1
                    val to = entry.arguments?.getInt(Routes.ARG_TO) ?: 2
                    VersionDiffScreen(
                        vm = vm,
                        articleId = id,
                        fromVersion = from,
                        toVersion = to,
                        onBack = { navController.popScreen(entry) }
                    )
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
                        onPickReviewer = { navController.navigate(Routes.pickReviewer(id)) },
                        onSavedAndCheck = { savedId ->
                            vm.runAiCheck(savedId)
                            navController.navigate(Routes.article(savedId)) {
                                popUpTo(Routes.HOME)
                            }
                        }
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
                        onEdit = { navController.navigate(Routes.edit(id)) },
                        onSent = {
                            navController.navigate(Routes.article(id)) {
                                popUpTo(Routes.HOME)
                            }
                        }
                    )
                }
            }

            AnimatedVisibility(
                visible = state.busy,
                modifier = Modifier.align(Alignment.TopCenter),
                enter = fadeIn(tween(AppMotion.fast)) + expandVertically(tween(AppMotion.fast)),
                exit = fadeOut(tween(AppMotion.medium)) + shrinkVertically(tween(AppMotion.medium))
            ) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = AppColors.Primary,
                    trackColor = AppColors.PrimaryContainer
                )
            }
        }
    }
}

private fun NavHostController.popScreen(entry: NavBackStackEntry) {
    if (currentBackStackEntry === entry && previousBackStackEntry != null) {
        popBackStack()
    }
}

private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo(Routes.HOME) { inclusive = false }
        launchSingleTop = true
    }
}
