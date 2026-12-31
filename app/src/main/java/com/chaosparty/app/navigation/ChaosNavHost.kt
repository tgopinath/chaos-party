package com.chaosparty.app.navigation

import com.chaosparty.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.navigation.navDeepLink
import com.chaosparty.app.features.online.OnlineEntryScreen
import com.chaosparty.app.features.online.OnlineRoomScreen
import com.chaosparty.app.core.audio.HapticKind
import com.chaosparty.app.core.audio.Sfx
import com.chaosparty.app.core.design.*
import com.chaosparty.app.domain.rules.AchievementDef
import com.chaosparty.app.features.games.ChooseGameScreen
import com.chaosparty.app.features.games.GameDetailScreen
import com.chaosparty.app.features.games.GamesScreen
import com.chaosparty.app.features.home.HomeScreen
import com.chaosparty.app.features.onboarding.OnboardingScreen
import com.chaosparty.app.features.onboarding.SplashScreen
import com.chaosparty.app.features.party.EditPlayersScreen
import com.chaosparty.app.features.party.PartyScreen
import com.chaosparty.app.features.party.setup.PartySetupScreen
import com.chaosparty.app.features.play.PlayScreen
import com.chaosparty.app.features.profile.AchievementsScreen
import com.chaosparty.app.features.profile.CustomContentScreen
import com.chaosparty.app.features.profile.PremiumScreen
import com.chaosparty.app.features.profile.ProfileScreen
import com.chaosparty.app.features.results.ChampionScreen
import com.chaosparty.app.features.results.ResultsScreen
import com.chaosparty.app.features.settings.SettingsScreen
import com.chaosparty.app.features.shell.AppViewModel
import com.chaosparty.app.features.wheel.WheelScreen
import com.chaosparty.app.features.bottle.BottleScreen
import com.chaosparty.app.features.charades.CharadesScreen
import kotlinx.coroutines.delay

private data class Tab(@androidx.annotation.StringRes val label: Int, val icon: ImageVector, val route: Any)

private val tabs = listOf(
    Tab(R.string.tab_home, Icons.Rounded.Home, HomeRoute),
    Tab(R.string.tab_games, Icons.Rounded.SportsEsports, GamesRoute()),
    Tab(R.string.tab_party, Icons.Rounded.Celebration, PartyRoute),
    Tab(R.string.tab_profile, Icons.Rounded.Person, ProfileRoute),
)

@Composable
fun ChaosNavHost(app: AppViewModel = hiltViewModel()) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val dest = entry?.destination
    val onTab = dest != null && (dest.hasRoute(HomeRoute::class) || dest.hasRoute(GamesRoute::class) || dest.hasRoute(PartyRoute::class) || dest.hasRoute(ProfileRoute::class))

    var toast by remember { mutableStateOf<AchievementDef?>(null) }
    val feedback = LocalFeedback.current
    LaunchedEffect(Unit) {
        app.unlocks.collect { def ->
            toast = def; feedback.sfx(Sfx.WIN); feedback.haptic(HapticKind.SUCCESS)
            delay(3200); toast = null
        }
    }

    Box(Modifier.fillMaxSize().background(Chaos.colors.background)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                NavHost(
                    navController = nav, startDestination = SplashRoute,
                    enterTransition = { fadeIn(tween(220)) + slideInHorizontally(tween(260)) { it / 12 } },
                    exitTransition = { fadeOut(tween(180)) },
                    popEnterTransition = { fadeIn(tween(220)) },
                    popExitTransition = { fadeOut(tween(180)) + slideOutHorizontally(tween(260)) { it / 12 } },
                ) { graph(nav, app) }
            }
            if (onTab) BottomBar(nav, dest)
        }
        AnimatedVisibility(
            visible = toast != null, modifier = Modifier.align(Alignment.TopCenter),
            enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut(),
        ) { toast?.let { AchievementToast(it) } }
    }
}

private fun androidx.navigation.NavGraphBuilder.graph(nav: NavHostController, app: AppViewModel) {
    composable<SplashRoute> {
        val done by app.onboardingDone.collectAsStateWithLifecycle()
        SplashScreen(onboardingDone = done) { onboarded ->
            nav.navigate(if (onboarded) HomeRoute else OnboardingRoute) { popUpTo(SplashRoute) { inclusive = true } }
        }
    }
    composable<OnboardingRoute> {
        OnboardingScreen(onFinish = { nav.navigate(HomeRoute) { popUpTo(OnboardingRoute) { inclusive = true } } })
    }
    composable<HomeRoute> { HomeScreen(nav) }
    composable<GamesRoute> { GamesScreen(nav, it.toRoute<GamesRoute>().category) }
    composable<PartyRoute> { PartyScreen(nav) }
    composable<ProfileRoute> { ProfileScreen(nav) }
    composable<SettingsRoute> { SettingsScreen(nav) }
    composable<GameDetailRoute> { GameDetailScreen(nav) }
    composable<PartySetupRoute> { PartySetupScreen(nav) }
    composable<PlayRoute> { PlayScreen(nav) }
    composable<ResultsRoute> { ResultsScreen(nav) }
    composable<ChampionRoute> { ChampionScreen(nav) }
    composable<WheelRoute> { WheelScreen(nav, it.toRoute<WheelRoute>().playerName) }
    composable<BottleRoute> { BottleScreen(nav) }
    composable<CharadesRoute> { CharadesScreen(nav) }
    composable<AchievementsRoute> { AchievementsScreen(nav) }
    composable<CustomContentRoute> { CustomContentScreen(nav) }
    composable<PremiumRoute> { PremiumScreen(nav) }
    composable<EditPlayersRoute> { EditPlayersScreen(nav) }
    composable<ChooseGameRoute> { ChooseGameScreen(nav) }
    composable<OnlineRoute>(deepLinks = listOf(navDeepLink { uriPattern = "chaosparty://join/{code}" })) {
        OnlineEntryScreen(nav, it.toRoute<OnlineRoute>().code)
    }
    composable<OnlineRoomRoute> { OnlineRoomScreen(nav, it.toRoute<OnlineRoomRoute>().code) }
}

/** Navigate to a bottom-tab destination keeping one copy of each tab. */
fun NavHostController.goTab(route: Any) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
private fun BottomBar(nav: NavHostController, dest: androidx.navigation.NavDestination?) {
    val c = Chaos.colors
    NavigationBar(containerColor = c.surface, tonalElevation = 0.dp) {
        tabs.forEach { tab ->
            val selected = dest?.hasRoute(tab.route::class) == true
            NavigationBarItem(
                selected = selected,
                onClick = { if (!selected) nav.navigate(tab.route) { popUpTo(HomeRoute) { saveState = true }; launchSingleTop = true; restoreState = true } },
                icon = { Icon(tab.icon, stringResource(tab.label)) },
                label = { Text(stringResource(tab.label), style = MaterialTheme.typography.labelMedium) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = Color.White, selectedTextColor = Palette.Pink,
                    indicatorColor = Palette.Purple, unselectedIconColor = c.textSecondary, unselectedTextColor = c.textSecondary,
                ),
            )
        }
    }
}

@Composable
private fun AchievementToast(def: AchievementDef) {
    Row(
        Modifier.statusBarsPadding().padding(16.dp).clip(RoundedCornerShape(20.dp)).background(Palette.party)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(def.icon, fontSize = 32.sp)
        Column {
            Text(stringResource(R.string.achievement_unlocked), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
            Text(def.localTitle(), style = MaterialTheme.typography.titleLarge, color = Color.White)
        }
    }
}
