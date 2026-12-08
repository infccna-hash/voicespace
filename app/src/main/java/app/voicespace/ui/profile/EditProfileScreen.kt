package app.voicespace.ui.profile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.ImageBucket
import app.voicespace.data.ImageUploader
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.profile.ProfileRepository
import app.voicespace.domain.HandleRules
import app.voicespace.domain.ProfileRules
import app.voicespace.ui.common.Avatar
import app.voicespace.ui.common.LoadingBox
import app.voicespace.ui.common.PrimaryButton
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class EditProfileUi(
    val loading: Boolean = true,
    val handle: String = "",
    val originalHandle: String? = null,
    val bio: String = "",
    val avatarUrl: String? = null,
    val newAvatar: Uri? = null,
    val handleError: String? = null,
    val handleAvailable: Boolean? = null,
    val saving: Boolean = false,
    val error: String? = null,
) {
    val canSave: Boolean
        get() = !loading && !saving && HandleRules.validate(handle) == null &&
            handleError == null && (handleAvailable == true || handle == originalHandle)
}

@HiltViewModel
class EditProfileViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val profiles: ProfileRepository,
    private val uploader: ImageUploader,
) : ViewModel() {
    private val _ui = MutableStateFlow(EditProfileUi())
    val ui = _ui.asStateFlow()
    private var checkJob: Job? = null

    init {
        viewModelScope.launch {
            safeCall { profiles.getProfile(auth.requireUserId()) }
                .onSuccess { p ->
                    _ui.update {
                        it.copy(
                            loading = false,
                            handle = p?.handle.orEmpty(),
                            originalHandle = p?.handle,
                            bio = p?.bio.orEmpty(),
                            avatarUrl = p?.avatarUrl,
                        )
                    }
                }
                .onFailure { e -> _ui.update { it.copy(loading = false, error = e.userMessage()) } }
        }
    }

    fun onHandle(input: String) {
        val h = HandleRules.normalize(input).take(HandleRules.MAX)
        val formatError = if (h.isEmpty()) null else HandleRules.validate(h)
        _ui.update { it.copy(handle = h, handleError = formatError, handleAvailable = null) }
        checkJob?.cancel()
        if (formatError != null || h.isEmpty() || h == _ui.value.originalHandle) return
        checkJob = viewModelScope.launch {
            delay(400)  // debounce typing
            safeCall { profiles.isHandleAvailable(h, auth.requireUserId()) }.onSuccess { free ->
                _ui.update {
                    if (it.handle != h) it
                    else it.copy(handleAvailable = free, handleError = if (free) null else "That handle is taken.")
                }
            }
        }
    }

    fun onBio(text: String) = _ui.update { it.copy(bio = text.take(ProfileRules.BIO_MAX)) }
    fun onAvatar(uri: Uri?) { if (uri != null) _ui.update { it.copy(newAvatar = uri) } }

    fun save(onDone: () -> Unit) {
        val s = _ui.value
        if (!s.canSave) return
        _ui.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            safeCall {
                val uid = auth.requireUserId()
                val avatar = s.newAvatar?.let { uploader.upload(it, ImageBucket.AVATARS, uid) } ?: s.avatarUrl
                profiles.updateProfile(uid, s.handle, s.bio.trim().ifBlank { null }, avatar)
            }.onSuccess {
                _ui.update { it.copy(saving = false) }
                onDone()
            }.onFailure { e ->
                val msg = e.userMessage().let { m -> if (m.contains("already taken")) "That handle is taken." else m }
                _ui.update { it.copy(saving = false, error = msg) }
            }
        }
    }
}

@Composable
fun EditProfileScreen(
    onboarding: Boolean,
    onDone: () -> Unit,
    onBack: (() -> Unit)? = null,
    vm: EditProfileViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia(), vm::onAvatar)

    if (ui.loading) { LoadingBox(); return }

    // The button sits outside the scrolling part so the keyboard can never cover it.
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(top = 24.dp),
        ) {
            if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Spacer(Modifier.height(16.dp))
            Text(if (onboarding) "Pick a handle" else "Edit profile", style = MaterialTheme.typography.headlineMedium)
            if (onboarding) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "This is how people will know you. Your real name and email are never shown.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(28.dp))

            Box(
                Modifier.align(Alignment.CenterHorizontally).size(112.dp).clip(CircleShape)
                    .clickable { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            ) {
                if (ui.newAvatar != null) {
                    AsyncImage(ui.newAvatar, "Your new avatar", Modifier.size(112.dp).clip(CircleShape),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                } else {
                    Avatar(ui.avatarUrl, ui.handle.ifBlank { "?" }, 112.dp)
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.BottomEnd).size(34.dp),
                ) {
                    Icon(Icons.Rounded.CameraAlt, "Choose avatar", Modifier.padding(7.dp), tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
            Spacer(Modifier.height(28.dp))

            OutlinedTextField(
                value = ui.handle,
                onValueChange = vm::onHandle,
                label = { Text("Handle") },
                prefix = { Text("@") },
                singleLine = true,
                isError = ui.handleError != null,
                supportingText = {
                    Text(
                        ui.handleError
                            ?: if (ui.handleAvailable == true) "Available" else "3–20 characters: a–z, 0–9 and _",
                    )
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = ui.bio,
                onValueChange = vm::onBio,
                label = { Text("Bio (optional)") },
                supportingText = { Text("${ui.bio.length} / ${ProfileRules.BIO_MAX}") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp)) }
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            PrimaryButton(if (onboarding) "Continue" else "Save", { vm.save(onDone) }, enabled = ui.canSave, loading = ui.saving)
        }
    }
}
