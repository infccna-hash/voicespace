package app.voicespace.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.Category
import app.voicespace.data.Community
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.community.CommunityRepository
import app.voicespace.data.profile.ProfileRepository
import app.voicespace.ui.common.CommunityIcon
import app.voicespace.ui.common.LoadingBox
import app.voicespace.ui.common.MessageBox
import app.voicespace.ui.common.PrimaryButton
import app.voicespace.ui.common.formatMembers
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

const val MIN_ONBOARDING_COMMUNITIES = 3

data class PickUi(
    val loading: Boolean = true,
    val communities: List<Community> = emptyList(),
    val selected: Set<String> = emptySet(),
    val saving: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class PickCommunitiesViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val communities: CommunityRepository,
    private val profiles: ProfileRepository,
) : ViewModel() {
    private val _ui = MutableStateFlow(PickUi())
    val ui = _ui.asStateFlow()

    init { load() }

    fun load() {
        _ui.update { it.copy(loading = true, error = null) }
        viewModelScope.launch {
            safeCall {
                val uid = auth.requireUserId()
                communities.search("", null, limit = 60) to communities.joinedCommunities(uid).map { it.id }.toSet()
            }.onSuccess { (list, joined) ->
                _ui.update { it.copy(loading = false, communities = list, selected = it.selected + joined) }
            }.onFailure { e -> _ui.update { it.copy(loading = false, error = e.userMessage()) } }
        }
    }

    fun toggle(id: String) = _ui.update {
        it.copy(selected = if (id in it.selected) it.selected - id else it.selected + id)
    }

    fun finish(onDone: () -> Unit) {
        val picked = _ui.value.selected
        if (picked.size < MIN_ONBOARDING_COMMUNITIES) return
        _ui.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            safeCall {
                val uid = auth.requireUserId()
                communities.joinAll(picked, uid)
                profiles.completeOnboarding(uid)
            }.onSuccess { onDone() }
                .onFailure { e -> _ui.update { it.copy(saving = false, error = e.userMessage()) } }
        }
    }
}

@Composable
fun PickCommunitiesScreen(onDone: () -> Unit, vm: PickCommunitiesViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 32.dp, bottom = 8.dp)) {
            Text("Find your communities", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "Pick at least $MIN_ONBOARDING_COMMUNITIES. Your Communities feed is built from these.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(Modifier.weight(1f)) {
            when {
                ui.loading -> LoadingBox()
                ui.error != null && ui.communities.isEmpty() ->
                    MessageBox("Couldn't load communities", ui.error, actionLabel = "Retry", onAction = vm::load)
                ui.communities.isEmpty() ->
                    MessageBox("No communities yet", "Run supabase/seed.sql to add starter communities.", Icons.Rounded.Groups)
                else -> LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(ui.communities, key = { it.id }) { c ->
                        val checked = c.id in ui.selected
                        ListItem(
                            headlineContent = { Text(c.name) },
                            supportingContent = {
                                Text("${Category.from(c.category).label} · ${formatMembers(c.memberCount)}")
                            },
                            leadingContent = { CommunityIcon(c.iconUrl, c.name, 44.dp) },
                            trailingContent = { if (checked) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) },
                            colors = ListItemDefaults.colors(
                                containerColor = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                            ),
                            modifier = Modifier.clip(RoundedCornerShape(16.dp))
                                .toggleable(checked, role = Role.Checkbox) { vm.toggle(c.id) },
                        )
                    }
                }
            }
        }
        Column(Modifier.padding(24.dp)) {
            ui.error?.takeIf { ui.communities.isNotEmpty() }?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp))
            }
            val remaining = MIN_ONBOARDING_COMMUNITIES - ui.selected.size
            PrimaryButton(
                if (remaining > 0) "Pick $remaining more" else "Continue",
                { vm.finish(onDone) },
                enabled = remaining <= 0,
                loading = ui.saving,
            )
        }
    }
}

