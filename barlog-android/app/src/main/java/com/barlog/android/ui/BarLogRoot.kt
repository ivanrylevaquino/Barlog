package com.barlog.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.barlog.android.barLog
import com.barlog.android.ui.components.EmptyState
import com.barlog.android.ui.components.PageTitle
import com.barlog.android.ui.components.SecondaryButton
import androidx.navigation.NavType
import androidx.navigation.navArgument
import com.barlog.android.ui.compare.CompareScreen
import com.barlog.android.ui.history.HistoryScreen
import com.barlog.android.ui.journal.JournalEntryScreen
import com.barlog.android.ui.journal.JournalListScreen
import com.barlog.android.ui.profile.ProfileScreen
import com.barlog.android.ui.progress.ProgressScreen
import com.barlog.android.ui.set.SetDetailScreen
import com.barlog.android.ui.home.HomeScreen
import com.barlog.android.ui.login.LoginScreen
import com.barlog.android.ui.workout.WorkoutScreen
import com.barlog.android.ui.theme.BarLogColors
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    Home("home", "Home", Icons.Outlined.Home),
    Workout("workout", "Workout", Icons.Outlined.FitnessCenter),
    History("history", "History", Icons.Outlined.History),
    Progress("progress", "Progress", Icons.AutoMirrored.Outlined.TrendingUp),
    Profile("profile", "Profile", Icons.Outlined.Person)
}

/** Login when signed out, otherwise the tabbed app. A 401 anywhere clears the session and lands here. */
@Composable
fun BarLogRoot() {
    val app = LocalContext.current.barLog
    val user by app.session.user.collectAsStateWithLifecycle()

    if (user == null) {
        LoginScreen()
        return
    }

    // Refresh the cached profile once per sign-in; failures are ignored (a 401 signs out by itself).
    LaunchedEffect(user?.userId) { runCatching { app.api.getMe() } }

    val nav = rememberNavController()
    Scaffold(
        containerColor = BarLogColors.Bg,
        bottomBar = { BottomBar(nav) }
    ) { padding ->
        NavHost(nav, startDestination = Tab.Home.route, modifier = Modifier.padding(padding)) {
            val openSet = { id: String -> nav.navigate("set/$id") }
            composable(Tab.Home.route) {
                HomeScreen(
                    onStartWorkout = { nav.goTo(Tab.Workout) },
                    onSeeHistory = { nav.goTo(Tab.History) },
                    onOpenSet = openSet,
                    onJournal = { nav.navigate("journal") },
                    onCompare = { nav.navigate("compare") }
                )
            }
            composable(Tab.Workout.route) {
                WorkoutScreen(onFinished = { id -> nav.navigate("journal/$id?new=true") }, onOpenSet = openSet)
            }
            composable(Tab.History.route) {
                HistoryScreen(onOpenSet = openSet, onOpenJournal = { id -> nav.navigate("journal/$id") })
            }
            composable(Tab.Progress.route) { ProgressScreen(onCompare = { nav.navigate("compare") }) }
            composable(Tab.Profile.route) { ProfileScreen(onJournal = { nav.navigate("journal") }) }
            composable("set/{id}") { entry ->
                SetDetailScreen(entry.arguments?.getString("id").orEmpty(), onBack = { nav.popBackStack() },
                    onCompare = { id -> nav.navigate("compare?a=$id") })
            }
            composable("compare?a={a}", arguments = listOf(navArgument("a") { nullable = true; type = NavType.StringType })) { entry ->
                CompareScreen(entry.arguments?.getString("a"), onBack = { nav.popBackStack() })
            }
            composable("journal") {
                JournalListScreen(onOpen = { id -> nav.navigate("journal/$id") }, onBack = { nav.popBackStack() })
            }
            composable("journal/{id}?new={new}", arguments = listOf(navArgument("new") { type = NavType.BoolType; defaultValue = false })) { entry ->
                val isNew = entry.arguments?.getBoolean("new") == true
                JournalEntryScreen(
                    entry.arguments?.getString("id").orEmpty(), isNew,
                    onDone = { if (isNew) nav.goTo(Tab.History) else nav.popBackStack() },
                    onWorkout = { nav.goTo(Tab.Workout) }
                )
            }
        }
    }
}

@Composable
private fun BottomBar(nav: NavHostController) {
    val entry by nav.currentBackStackEntryAsState()
    NavigationBar(containerColor = BarLogColors.Surface, tonalElevation = 0.dp) {
        Tab.entries.forEach { tab ->
            val selected = entry?.destination?.hierarchy?.any { it.route == tab.route } == true
            NavigationBarItem(
                selected = selected,
                onClick = { nav.goTo(tab) },
                icon = { Icon(tab.icon, contentDescription = null) },
                label = { Text(tab.label) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = BarLogColors.AccentInk,
                    selectedTextColor = BarLogColors.AccentInk,
                    indicatorColor = BarLogColors.AccentSoft,
                    unselectedIconColor = BarLogColors.Muted,
                    unselectedTextColor = BarLogColors.Muted
                )
            )
        }
    }
}

private fun NavHostController.goTo(tab: Tab) = navigate(tab.route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(PaddingValues(20.dp, 24.dp)),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content
    )
}

/** Pull down to re-fetch, so changes made on the web show up without restarting the app. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefreshableScreen(refreshing: Boolean, onRefresh: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        ScreenColumn(content)
    }
}

