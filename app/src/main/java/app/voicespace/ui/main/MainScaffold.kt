package app.voicespace.ui.main

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import app.voicespace.ui.communities.CommunityScreen
import app.voicespace.ui.communities.CreateCommunityScreen
import app.voicespace.ui.communities.DiscoverScreen
import app.voicespace.ui.communities.MembersScreen
import app.voicespace.ui.home.ChatsPlaceholder
import app.voicespace.ui.home.HomeScreen
import app.voicespace.ui.record.RecordScreen
import app.voicespace.ui.feed.MiniPlayer
import androidx.compose.foundation.layout.Column
import app.voicespace.ui.profile.EditProfileScreen
import app.voicespace.ui.profile.ProfileScreen
import app.voicespace.ui.settings.SettingsScreen
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass

@Serializable object HomeRoute
@Serializable object DiscoverRoute
@Serializable object RecordRoute
@Serializable object ChatsRoute
@Serializable object MyProfileRoute
@Serializable data class UserProfileRoute(val userId: String)
@Serializable data class CommunityRoute(val communityId: String)
@Serializable data class MembersRoute(val communityId: String)
@Serializable object CreateCommunityRoute
@Serializable object EditProfileRoute
@Serializable object SettingsRoute

private data class Tab(val route: Any, val routeClass: KClass<*>, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    Tab(HomeRoute, HomeRoute::class, "Home", Icons.Outlined.Home, Icons.Filled.Home),
    Tab(DiscoverRoute, DiscoverRoute::class, "Discover", Icons.Outlined.Explore, Icons.Filled.Explore),
    Tab(RecordRoute, RecordRoute::class, "Record", Icons.Filled.Mic, Icons.Filled.Mic),
    Tab(ChatsRoute, ChatsRoute::class, "Chats", Icons.AutoMirrored.Outlined.Chat, Icons.AutoMirrored.Filled.Chat),
    Tab(MyProfileRoute, MyProfileRoute::class, "Profile", Icons.Outlined.Person, Icons.Filled.Person),
)

@Composable
fun MainScaffold() {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val destination = backStack?.destination
    val showBar = tabs.any { tab -> destination?.hierarchy?.any { it.hasRoute(tab.routeClass) } == true }

    Scaffold(
        bottomBar = {
            Column {
            MiniPlayer()
            if (showBar) NavigationBar {
                tabs.forEach { tab ->
                    val selected = destination?.hierarchy?.any { it.hasRoute(tab.routeClass) } == true
                    val isRecord = tab.route == RecordRoute
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(if (selected) tab.selectedIcon else tab.icon, null) },
                        label = { Text(tab.label) },
                        colors = if (isRecord) NavigationBarItemDefaults.colors(
                            unselectedIconColor = MaterialTheme.colorScheme.primary,
                        ) else NavigationBarItemDefaults.colors(),
                    )
                }
            }
            }
        },
    ) { padding ->
        val openCommunity: (String) -> Unit = { nav.navigate(CommunityRoute(it)) }
        val openUser: (String) -> Unit = { nav.navigate(UserProfileRoute(it)) }
        NavHost(nav, startDestination = HomeRoute, modifier = Modifier.padding(padding)) {
            composable<HomeRoute> {
                HomeScreen(onOpenCommunity = openCommunity, onOpenUser = openUser, onDiscover = { nav.navigate(DiscoverRoute) })
            }
            composable<DiscoverRoute> {
                DiscoverScreen(onOpenCommunity = openCommunity, onCreate = { nav.navigate(CreateCommunityRoute) })
            }
            composable<RecordRoute> {
                RecordScreen(
                    onPublished = { communityId -> nav.navigate(CommunityRoute(communityId)) },
                    onDiscover = { nav.navigate(DiscoverRoute) },
                    onLeave = { nav.popBackStack() },
                )
            }
            composable<ChatsRoute> { ChatsPlaceholder() }
            composable<MyProfileRoute> {
                ProfileScreen(
                    userId = null,
                    onOpenCommunity = openCommunity,
                    onEdit = { nav.navigate(EditProfileRoute) },
                    onSettings = { nav.navigate(SettingsRoute) },
                    onBack = null,
                )
            }
            composable<UserProfileRoute> { entry ->
                ProfileScreen(
                    userId = entry.toRoute<UserProfileRoute>().userId,
                    onOpenCommunity = openCommunity,
                    onEdit = { nav.navigate(EditProfileRoute) },
                    onSettings = { nav.navigate(SettingsRoute) },
                    onBack = { nav.popBackStack() },
                )
            }
            composable<CommunityRoute> {
                CommunityScreen(
                    onBack = { nav.popBackStack() },
                    onMembers = { id -> nav.navigate(MembersRoute(id)) },
                    onOpenUser = openUser,
                    onRecord = {
                        nav.navigate(RecordRoute) {
                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable<MembersRoute> { MembersScreen(onBack = { nav.popBackStack() }, onOpenUser = openUser) }
            composable<CreateCommunityRoute> {
                CreateCommunityScreen(
                    onBack = { nav.popBackStack() },
                    onCreated = { id -> nav.navigate(CommunityRoute(id)) { popUpTo<CreateCommunityRoute> { inclusive = true } } },
                )
            }
            composable<EditProfileRoute> {
                EditProfileScreen(onboarding = false, onDone = { nav.popBackStack() }, onBack = { nav.popBackStack() })
            }
            composable<SettingsRoute> { SettingsScreen(onBack = { nav.popBackStack() }) }
        }
    }
}
