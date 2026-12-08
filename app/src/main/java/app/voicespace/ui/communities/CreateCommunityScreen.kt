package app.voicespace.ui.communities

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.Category
import app.voicespace.data.ImageBucket
import app.voicespace.data.ImageUploader
import app.voicespace.data.NewCommunity
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.community.CommunityRepository
import app.voicespace.domain.CommunityRules
import app.voicespace.ui.common.CommunityIcon
import app.voicespace.ui.common.PrimaryButton
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CreateCommunityUi(
    val name: String = "",
    val description: String = "",
    val category: Category? = null,
    val icon: Uri? = null,
    val saving: Boolean = false,
    val error: String? = null,
) {
    val nameError: String? get() = if (name.isBlank()) null else CommunityRules.validateName(name)
    val canSave: Boolean get() = !saving && name.isNotBlank() && nameError == null && category != null
}

@HiltViewModel
class CreateCommunityViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val repo: CommunityRepository,
    private val uploader: ImageUploader,
) : ViewModel() {
    private val _ui = MutableStateFlow(CreateCommunityUi())
    val ui = _ui.asStateFlow()

    fun onName(v: String) = _ui.update { it.copy(name = v.take(CommunityRules.NAME_MAX), error = null) }
    fun onDescription(v: String) = _ui.update { it.copy(description = v.take(CommunityRules.DESCRIPTION_MAX)) }
    fun onCategory(c: Category) = _ui.update { it.copy(category = c) }
    fun onIcon(uri: Uri?) { if (uri != null) _ui.update { it.copy(icon = uri) } }

    fun create(onCreated: (String) -> Unit) {
        val s = _ui.value
        if (!s.canSave) return
        _ui.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            safeCall {
                val uid = auth.requireUserId()
                val iconUrl = s.icon?.let { uploader.upload(it, ImageBucket.COMMUNITY_ICONS, uid) }
                repo.create(NewCommunity(s.name.trim(), s.description.trim(), s.category!!.key, iconUrl, uid))
            }.onSuccess { onCreated(it.id) }
                .onFailure { e ->
                    val msg = e.userMessage().let { m -> if (m.contains("already taken")) "A community with that name already exists." else m }
                    _ui.update { it.copy(saving = false, error = msg) }
                }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateCommunityScreen(onBack: () -> Unit, onCreated: (String) -> Unit, vm: CreateCommunityViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), vm::onIcon)
    var categoryOpen by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopAppBar(
            title = { Text("New community") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val iconModifier = Modifier.size(72.dp).clip(RoundedCornerShape(20.dp))
                    .clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                if (ui.icon != null) {
                    AsyncImage(ui.icon, "Community icon", iconModifier, contentScale = ContentScale.Crop)
                } else {
                    CommunityIcon(null, ui.name.ifBlank { "+" }, 72.dp, iconModifier)
                }
                Spacer(Modifier.width(16.dp))
                Text(
                    "Tap to choose an icon",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = ui.name,
                onValueChange = vm::onName,
                label = { Text("Name") },
                singleLine = true,
                isError = ui.nameError != null,
                supportingText = { Text(ui.nameError ?: "${ui.name.length} / ${CommunityRules.NAME_MAX}") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            ExposedDropdownMenuBox(expanded = categoryOpen, onExpandedChange = { categoryOpen = it }) {
                OutlinedTextField(
                    value = ui.category?.label.orEmpty(),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Category") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(categoryOpen) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(expanded = categoryOpen, onDismissRequest = { categoryOpen = false }) {
                    Category.entries.forEach { c ->
                        DropdownMenuItem(text = { Text(c.label) }, onClick = { vm.onCategory(c); categoryOpen = false })
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = ui.description,
                onValueChange = vm::onDescription,
                label = { Text("Description") },
                supportingText = { Text("${ui.description.length} / ${CommunityRules.DESCRIPTION_MAX}") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "You'll be the owner and moderator. You can remove posts and ban members who break the rules.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 12.dp)) }
        }
        PrimaryButton("Create community", { vm.create(onCreated) }, Modifier.padding(20.dp), enabled = ui.canSave, loading = ui.saving)
    }
}
