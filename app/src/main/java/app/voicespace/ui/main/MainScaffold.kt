package app.voicespace.ui.main

import androidx.compose.ui.text.font.FontWeight

import androidx.compose.ui.unit.sp

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import kotlinx.coroutines.launch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.voicespace.ui.theme.Rift
import androidx.compose.ui.unit.dp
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
import app.voicespace.ui.home.HomeScreen
import app.voicespace.ui.record.RecordScreen
import app.voicespace.ui.feed.MiniPlayer
import androidx.compose.foundation.layout.Column
import app.voicespace.ui.profile.EditProfileScreen
import app.voicespace.ui.profile.ProfileScreen
import app.voicespace.ui.settings.SettingsScreen
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass

/** App-wide screen chrome switches (e.g. the recorder's full-screen editor hides the bottom bar). */
object Chrome {
    val hideBottomBar = androidx.compose.runtime.mutableStateOf(false)
}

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
@Serializable object DriveRoute
@Serializable data class ConversationRoute(val conversationId: String)
@Serializable object NewChatRoute
@Serializable data class ModQueueRoute(val communityId: String)
@Serializable data class LegalRoute(val doc: String)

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
    val showBar = tabs.any { tab -> destination?.hierarchy?.any { it.hasRoute(tab.routeClass) } == true } && !Chrome.hideBottomBar.value
    // Unread badge on Chats: refreshed live and whenever the screen changes.
    val chats: app.voicespace.ui.chat.ChatsViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    val chatsUi by chats.ui.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(destination?.route) { chats.refresh() }

    Scaffold(
        bottomBar = {
            Column {
            MiniPlayer()
            if (showBar) RiftNavBar(
                tabs = tabs,
                chatUnread = chatsUi.unread,
                isSelected = { tab -> destination?.hierarchy?.any { it.hasRoute(tab.routeClass) } == true },
                onSelect = { tab ->
                    nav.navigate(tab.route) {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
            )
            }
        },
    ) { padding ->
        val openCommunity: (String) -> Unit = { nav.navigate(CommunityRoute(it)) }
        val openUser: (String) -> Unit = { nav.navigate(UserProfileRoute(it)) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        val startChat: (String) -> Unit = { uid ->
            scope.launch { chats.startWith(uid)?.let { id -> nav.navigate(ConversationRoute(id)) } }
        }
        NavHost(nav, startDestination = HomeRoute, modifier = Modifier.padding(padding)) {
            composable<HomeRoute> {
                HomeScreen(
                    onOpenCommunity = openCommunity, onOpenUser = openUser, onDiscover = { nav.navigate(DiscoverRoute) },
                    onDrive = { nav.navigate(DriveRoute) },
                )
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
            composable<ChatsRoute> {
                app.voicespace.ui.chat.ChatsScreen(onOpen = { nav.navigate(ConversationRoute(it)) }, onNew = { nav.navigate(NewChatRoute) })
            }
            composable<ConversationRoute> { entry ->
                app.voicespace.ui.chat.ConversationScreen(
                    conversationId = entry.toRoute<ConversationRoute>().conversationId,
                    onBack = { nav.popBackStack() }, onOpenUser = openUser,
                )
            }
            composable<NewChatRoute> {
                app.voicespace.ui.chat.NewChatScreen(onBack = { nav.popBackStack() }, onOpened = { id ->
                    nav.navigate(ConversationRoute(id)) { popUpTo<NewChatRoute> { inclusive = true } }
                })
            }
            composable<MyProfileRoute> {
                ProfileScreen(
                    userId = null,
                    onOpenCommunity = openCommunity,
                    onEdit = { nav.navigate(EditProfileRoute) },
                    onSettings = { nav.navigate(SettingsRoute) },
                    onBack = null,
                    onOpenUser = openUser,
                )
            }
            composable<UserProfileRoute> { entry ->
                ProfileScreen(
                    userId = entry.toRoute<UserProfileRoute>().userId,
                    onOpenCommunity = openCommunity,
                    onEdit = { nav.navigate(EditProfileRoute) },
                    onSettings = { nav.navigate(SettingsRoute) },
                    onBack = { nav.popBackStack() },
                    onOpenUser = openUser,
                    onMessage = { uid -> startChat(uid) },
                )
            }
            composable<CommunityRoute> {
                CommunityScreen(
                    onBack = { nav.popBackStack() },
                    onMembers = { id -> nav.navigate(MembersRoute(id)) },
                    onReports = { id -> nav.navigate(ModQueueRoute(id)) },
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
            composable<SettingsRoute> { SettingsScreen(onBack = { nav.popBackStack() }, onOpenLegal = { nav.navigate(LegalRoute(it)) }) }
            composable<ModQueueRoute> { entry ->
                app.voicespace.ui.communities.ModQueueScreen(entry.toRoute<ModQueueRoute>().communityId, onBack = { nav.popBackStack() }, onOpenUser = openUser)
            }
            composable<LegalRoute> { entry ->
                app.voicespace.ui.legal.LegalScreen(app.voicespace.ui.legal.LegalDoc.from(entry.toRoute<LegalRoute>().doc), onBack = { nav.popBackStack() })
            }
            composable<DriveRoute> { app.voicespace.ui.drive.DriveScreen(onExit = { nav.popBackStack() }) }
        }
    }
}

/** Floating glass bar; Record is a glowing portal in the middle. */
@Composable
private fun RiftNavBar(tabs: List<Tab>, isSelected: (Tab) -> Boolean, onSelect: (Tab) -> Unit, chatUnread: Int = 0) {
    Box(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Rift.Void.copy(alpha = 0.9f))))
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(24.dp))
                .background(Rift.Nebula.copy(alpha = 0.85f))
                .border(1.dp, Rift.Line, RoundedCornerShape(24.dp))
                .selectableGroup(),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                val selected = isSelected(tab)
                if (tab.route == RecordRoute) {
                    Box(
                        Modifier.size(56.dp)
                            .drawBehind {
                                drawCircle(Brush.radialGradient(listOf(Rift.Violet.copy(alpha = 0.7f), Color.Transparent)), size.minDimension * 0.85f)
                            }
                            .clip(CircleShape)
                            .background(Brush.radialGradient(listOf(Rift.Violet, Color(0xFF5A3FD6))))
                            .border(2.dp, Rift.Cyan.copy(alpha = if (selected) 0.9f else 0.4f), CircleShape)
                            .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(tab) })
                            .semantics { contentDescription = tab.label },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Mic, null, tint = Rift.Starlight, modifier = Modifier.size(26.dp)) }
                } else {
                    Box(
                        Modifier.size(52.dp).clip(CircleShape)
                            .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(tab) })
                            .semantics { contentDescription = tab.label },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (selected) tab.selectedIcon else tab.icon, null,
                            tint = if (selected) Rift.Cyan else Rift.Muted,
                            modifier = Modifier.size(24.dp),
                        )
                        if (selected) Box(
                            Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).size(4.dp)
                                .background(Rift.Cyan, CircleShape),
                        )
                        if (tab.route == ChatsRoute && chatUnread > 0) Box(
                            Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 6.dp)
                                .size(18.dp).background(Rift.Magenta, CircleShape)
                                .semantics { contentDescription = "$chatUnread unread" },
                            contentAlignment = Alignment.Center,
                        ) { Text(if (chatUnread > 9) "9+" else "$chatUnread", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}
