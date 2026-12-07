package app.voicespace.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.People
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.safeCall
import app.voicespace.data.Community
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.community.CommunityRepository
import app.voicespace.ui.common.CommunityIcon
import app.voicespace.ui.common.MessageBox
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val communities: CommunityRepository,
) : ViewModel() {
    private val _joined = MutableStateFlow<List<Community>>(emptyList())
    val joined = _joined.asStateFlow()

    fun refresh() {
        viewModelScope.launch {
            safeCall { communities.joinedCommunities(auth.requireUserId()) }.onSuccess { _joined.value = it }
        }
    }
}

private val homeTabs = listOf("For You", "Following", "Communities")

@Composable
fun HomeScreen(onOpenCommunity: (String) -> Unit, onDiscover: () -> Unit, vm: HomeViewModel = hiltViewModel()) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val joined by vm.joined.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refresh() }

    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(selectedTabIndex = tab) {
            homeTabs.forEachIndexed { i, title ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title) })
            }
        }
        Box(Modifier.weight(1f)) {
            when (tab) {
                // Feeds are built in phases 2 (Following / Communities) and 5 (For You).
                0 -> MessageBox(
                    "Your For You feed is warming up",
                    "Once people start posting, voice posts picked for you will play here, one per screen.",
                    Icons.Outlined.GraphicEq,
                )
                1 -> MessageBox(
                    "Nothing from people you follow yet",
                    "Follow people whose voices you like and their posts will show up here.",
                    Icons.Outlined.People,
                )
                else -> Column {
                    if (joined.isNotEmpty()) {
                        Text(
                            "Your communities",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
                        )
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            items(joined, key = { it.id }) { c ->
                                Column(
                                    Modifier.width(72.dp).clickable { onOpenCommunity(c.id) },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    CommunityIcon(c.iconUrl, c.name, 60.dp)
                                    Text(
                                        c.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                    MessageBox(
                        "No posts yet",
                        "Posts from your communities will appear here.",
                        Icons.Outlined.Mic,
                        actionLabel = "Discover more communities",
                        onAction = onDiscover,
                    )
                }
            }
        }
    }
}

@Composable
fun RecordPlaceholder() = MessageBox(
    "Recording is on the way",
    "Soon you'll record, clean up and publish voice posts from here.",
    Icons.Outlined.Mic,
)

@Composable
fun ChatsPlaceholder() = MessageBox(
    "Voice chats are on the way",
    "Private voice messages with people you follow will live here.",
    Icons.AutoMirrored.Outlined.Chat,
)
