package app.voicespace.ui.communities

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.Category
import app.voicespace.data.Community
import app.voicespace.data.community.CommunityRepository
import app.voicespace.ui.common.CommunityIcon
import app.voicespace.ui.common.LoadingBox
import app.voicespace.ui.common.MessageBox
import app.voicespace.ui.common.formatMembers
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DiscoverUi(
    val query: String = "",
    val category: Category? = null,
    val loading: Boolean = true,
    val results: List<Community> = emptyList(),
    val error: String? = null,
)

@OptIn(FlowPreview::class)
@HiltViewModel
class DiscoverViewModel @Inject constructor(private val repo: CommunityRepository) : ViewModel() {
    private val _ui = MutableStateFlow(DiscoverUi())
    val ui = _ui.asStateFlow()
    private val query = MutableStateFlow("")
    private val category = MutableStateFlow<Category?>(null)

    init {
        viewModelScope.launch {
            combine(query.debounce(300), category) { q, c -> q.trim() to c }
                .distinctUntilChanged()
                .collect { (q, c) -> search(q, c) }
        }
    }

    fun onQuery(q: String) { _ui.update { it.copy(query = q) }; query.value = q }
    fun onCategory(c: Category?) { _ui.update { it.copy(category = c) }; category.value = c }
    fun retry() = viewModelScope.launch { search(query.value.trim(), category.value) }

    private suspend fun search(q: String, c: Category?) {
        _ui.update { it.copy(loading = true, error = null) }
        safeCall { repo.search(q, c?.key) }
            .onSuccess { list -> _ui.update { it.copy(loading = false, results = list) } }
            .onFailure { e -> _ui.update { it.copy(loading = false, error = e.userMessage()) } }
    }
}

@Composable
fun DiscoverScreen(onOpenCommunity: (String) -> Unit, onCreate: () -> Unit, vm: DiscoverViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            OutlinedTextField(
                value = ui.query,
                onValueChange = vm::onQuery,
                placeholder = { Text("Search communities") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp),
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { FilterChip(selected = ui.category == null, onClick = { vm.onCategory(null) }, label = { Text("All") }) }
                items(Category.entries) { c ->
                    FilterChip(
                        selected = ui.category == c,
                        onClick = { vm.onCategory(if (ui.category == c) null else c) },
                        label = { Text(c.label) },
                    )
                }
            }
            Box(Modifier.weight(1f)) {
                when {
                    ui.loading && ui.results.isEmpty() -> LoadingBox()
                    ui.error != null -> MessageBox("Couldn't load communities", ui.error, actionLabel = "Retry", onAction = { vm.retry() })
                    ui.results.isEmpty() -> MessageBox(
                        "No communities found",
                        "Try a different search, or start the community yourself.",
                        Icons.Outlined.SearchOff,
                    )
                    else -> LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 96.dp)) {
                        items(ui.results, key = { it.id }) { c -> CommunityRow(c) { onOpenCommunity(c.id) } }
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = onCreate,
            icon = { Icon(Icons.Filled.Add, null) },
            text = { Text("Create") },
            modifier = Modifier.align(androidx.compose.ui.Alignment.BottomEnd).padding(16.dp),
        )
    }
}

@Composable
fun CommunityRow(c: Community, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                c.description.ifBlank { Category.from(c.category).label },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        overlineContent = { Text("${Category.from(c.category).label} · ${formatMembers(c.memberCount)}") },
        leadingContent = { CommunityIcon(c.iconUrl, c.name, 48.dp) },
        modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick),
    )
}

