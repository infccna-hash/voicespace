package app.voicespace.ui.social

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.social.ReportReason
import app.voicespace.data.social.ReportTarget
import app.voicespace.data.social.SocialRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Report, block, mute and "not interested", usable from any screen. Results come back as a
 * short message to show (a snackbar or toast).
 */
@HiltViewModel
class SafetyViewModel @Inject constructor(
    private val auth: AuthRepository,
    private val social: SocialRepository,
) : ViewModel() {
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()

    private fun run(done: String, block: suspend (me: String) -> Unit, onOk: () -> Unit = {}) {
        _busy.value = true
        viewModelScope.launch {
            safeCall { block(auth.requireUserId()) }
                .onSuccess { _messages.tryEmit(done); onOk() }
                .onFailure { e -> _messages.tryEmit(e.userMessage()) }
            _busy.value = false
        }
    }

    fun report(target: ReportTarget, id: String, reason: ReportReason, details: String?, onOk: () -> Unit = {}) =
        run("Thanks. We'll review it.", { me -> social.report(me, target, id, reason, details) }, onOk)

    fun block(userId: String, handle: String?, onOk: () -> Unit = {}) =
        run("Blocked @${handle ?: "user"}. You won't see or hear each other.", { me -> social.block(me, userId) }, onOk)

    fun unblock(userId: String, onOk: () -> Unit = {}) = run("Unblocked.", { me -> social.unblock(me, userId) }, onOk)

    fun notInterested(postId: String, onOk: () -> Unit = {}) =
        run("Got it. You'll hear less like this.", { me -> social.notInterested(me, postId) }, onOk)

    fun muteCommunity(communityId: String, name: String?, onOk: () -> Unit = {}) =
        run("Muted ${name ?: "this community"} in For You.", { me -> social.setCommunityMuted(me, communityId, true) }, onOk)
}

/** Pick a reason (and optionally add details), then send the report. */
@Composable
fun ReportDialog(
    target: ReportTarget,
    targetId: String,
    what: String,
    onDone: () -> Unit,
    vm: SafetyViewModel = hiltViewModel(),
) {
    var reason by remember { mutableStateOf<ReportReason?>(null) }
    var details by remember { mutableStateOf("") }
    val busy by vm.busy.collectAsStateWithLifecycle()
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Report $what") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "What's wrong? Reports are private: the person won't know it was you.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                ReportReason.entries.forEach { r ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = reason == r, onClick = { reason = r }, role = Role.RadioButton)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = reason == r, onClick = null)
                        Text(r.label, modifier = Modifier.padding(start = 8.dp))
                    }
                }
                OutlinedTextField(
                    value = details, onValueChange = { details = it.take(500) },
                    label = { Text("Details (optional)") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), maxLines = 4,
                )
                if (reason == ReportReason.CHILD_SAFETY || reason == ReportReason.SELF_HARM) {
                    Text(
                        "If someone is in immediate danger, contact your local emergency services now.",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            if (busy) CircularProgressIndicator(Modifier.padding(8.dp))
            else TextButton(enabled = reason != null, onClick = { reason?.let { vm.report(target, targetId, it, details, onOk = onDone) } }) { Text("Send report") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}

/** "Block @x?" confirmation. */
@Composable
fun BlockDialog(userId: String, handle: String?, onDone: (blocked: Boolean) -> Unit, vm: SafetyViewModel = hiltViewModel()) {
    AlertDialog(
        onDismissRequest = { onDone(false) },
        title = { Text("Block @${handle ?: "this person"}?") },
        text = { Text("You won't see or hear each other's posts, comments or messages, and any follows between you are removed. They aren't told. You can unblock in Settings.") },
        confirmButton = { TextButton(onClick = { vm.block(userId, handle) { onDone(true) } }) { Text("Block") } },
        dismissButton = { TextButton(onClick = { onDone(false) }) { Text("Cancel") } },
    )
}

/** Shows the safety actions' results as short toasts. */
@Composable
fun SafetyToasts(vm: SafetyViewModel = hiltViewModel()) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(vm) {
        vm.messages.collect { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show() }
    }
}
