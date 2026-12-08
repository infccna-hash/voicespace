package app.voicespace.ui.communities

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.social.ReportReason
import app.voicespace.data.social.ReportedItem
import app.voicespace.data.social.SocialRepository
import app.voicespace.domain.Formatters
import app.voicespace.player.PlayerController
import app.voicespace.ui.common.LoadingBox
import app.voicespace.ui.common.MessageBox
import app.voicespace.ui.social.ClipBubble
import app.voicespace.ui.social.ClipPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ModQueueUi(val loading: Boolean = true, val items: List<ReportedItem> = emptyList(), val error: String? = null)

@HiltViewModel
class ModQueueViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val social: SocialRepository,
    player: PlayerController,
) : ViewModel() {
    private val _ui = MutableStateFlow(ModQueueUi())
    val ui = _ui.asStateFlow()
    val clips = ClipPlayer(context, viewModelScope, onStart = { player.pause() })
    private var communityId: String? = null

    fun load(id: String) {
        communityId = id
        viewModelScope.launch {
            safeCall { social.communityReports(id) }
                .onSuccess { list -> _ui.value = ModQueueUi(loading = false, items = list) }
                .onFailure { e -> _ui.value = ModQueueUi(loading = false, error = e.userMessage()) }
        }
    }

    fun play(item: ReportedItem) = clips.toggle(item.targetId) { social.reportedAudioUrl(item) }

    fun resolve(item: ReportedItem, remove: Boolean) {
        clips.stop()
        _ui.update { s -> s.copy(items = s.items.filterNot { it.targetId == item.targetId }) }
        viewModelScope.launch {
            safeCall { social.resolveReports(item, remove) }
                .onFailure { e -> _ui.update { it.copy(error = e.userMessage()) }; communityId?.let(::load) }
        }
    }

    override fun onCleared() = clips.release()
}

/** Reported posts and comments in a community, for its moderators: listen, then remove or keep. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModQueueScreen(communityId: String, onBack: () -> Unit, onOpenUser: (String) -> Unit, vm: ModQueueViewModel = hiltViewModel()) {
    LaunchedEffect(communityId) { vm.load(communityId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val clip by vm.clips.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Reports") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
        )
        when {
            ui.loading -> LoadingBox()
            ui.error != null && ui.items.isEmpty() -> MessageBox("Couldn't load reports", ui.error, actionLabel = "Retry", onAction = { vm.load(communityId) })
            ui.items.isEmpty() -> MessageBox("All clear", "Nothing reported in this community right now.", Icons.Rounded.VerifiedUser)
            else -> LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text(
                        "Listen before deciding. Anything reported by 3 or more people is hidden until you decide. " +
                            "Illegal content (for example anything sexual involving children) must also be reported to the app team.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(ui.items, key = { it.targetId }) { item ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Row {
                                Text(
                                    (if (item.targetType == "comment") "Comment" else "Post") + " by @${item.authorHandle ?: "someone"}",
                                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                                )
                                Text("${item.reports} report${if (item.reports == 1) "" else "s"}", color = MaterialTheme.colorScheme.error)
                            }
                            item.title?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            Text(
                                "First reported ${Formatters.ago(item.firstReported)}" + if (item.moderationStatus == "hidden") " · hidden for review" else "",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item.reasons.forEach { r -> AssistChip(onClick = {}, label = { Text(ReportReason.entries.firstOrNull { it.key == r }?.label ?: r) }) }
                            }
                            item.details.take(3).forEach { d -> Text("“$d”", style = MaterialTheme.typography.bodySmall) }
                            ClipBubble(item.durationMs, emptyList(), clip, clip.id == item.targetId, onToggle = { vm.play(item) }, modifier = Modifier.padding(vertical = 8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { vm.resolve(item, remove = false) }) { Text("Keep") }
                                Button(
                                    onClick = { vm.resolve(item, remove = true) },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                ) { Text("Remove") }
                                androidx.compose.material3.TextButton(onClick = { onOpenUser(item.authorId) }) { Text("View author") }
                            }
                        }
                    }
                }
            }
        }
    }
}
