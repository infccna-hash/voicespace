package app.voicespace.ui.onboarding

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.SessionManager
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.local.AgeGateStore
import app.voicespace.data.profile.ProfileRepository
import app.voicespace.domain.AgeGate
import app.voicespace.ui.common.PrimaryButton
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import javax.inject.Inject

data class AgeGateUi(val birthDate: LocalDate? = null, val busy: Boolean = false, val error: String? = null)

@HiltViewModel
class AgeGateViewModel @Inject constructor(
    private val store: AgeGateStore,
    private val profiles: ProfileRepository,
    private val auth: AuthRepository,
    private val session: SessionManager,
) : ViewModel() {
    private val _ui = MutableStateFlow(AgeGateUi())
    val ui = _ui.asStateFlow()

    fun setDate(date: LocalDate) = _ui.update { it.copy(birthDate = date, error = null) }

    fun submit(afterSignIn: Boolean, onPassed: () -> Unit) {
        val date = _ui.value.birthDate ?: return
        if (!AgeGate.isOldEnough(date, LocalDate.now())) {
            viewModelScope.launch { fail(afterSignIn) }
            return
        }
        if (!afterSignIn) {
            store.pendingBirthDate = date   // in memory only; confirmed once the account exists
            onPassed()
            return
        }
        _ui.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            safeCall { profiles.confirmAge(date) }
                .onSuccess { session.refresh() }
                .onFailure { e -> _ui.update { it.copy(busy = false, error = e.userMessage()) } }
        }
    }

    /**
     * Under 13: remember the failure on this device. If an account already exists (e.g. they
     * signed in with Google first) delete it so we keep no data about a child.
     */
    private suspend fun fail(afterSignIn: Boolean) {
        _ui.update { it.copy(busy = true) }
        if (afterSignIn) {
            safeCall { auth.deleteAccount() }.onFailure { safeCall { auth.signOut() } }
        }
        store.markFailed()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgeGateScreen(
    afterSignIn: Boolean,
    onPassed: () -> Unit,
    onBack: (() -> Unit)? = null,
    vm: AgeGateViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    var showPicker by remember { mutableStateOf(false) }
    val formatter = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Locale.getDefault()) }

    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(24.dp)) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        } else Spacer(Modifier.height(48.dp))
        Spacer(Modifier.height(24.dp))
        // Neutral wording: we don't tell people which age passes.
        Text("When's your birthday?", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "We use this to confirm you're eligible for VoiceSpace. It won't be shown on your profile or stored.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(28.dp))
        OutlinedButton(
            onClick = { showPicker = true },
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Icon(Icons.Outlined.CalendarMonth, null)
            Spacer(Modifier.padding(4.dp))
            Text(ui.birthDate?.format(formatter) ?: "Select date of birth")
        }
        if (ui.error != null) {
            Spacer(Modifier.height(12.dp))
            Text(ui.error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.weight(1f))
        PrimaryButton(
            "Continue",
            onClick = { vm.submit(afterSignIn, onPassed) },
            enabled = ui.birthDate != null,
            loading = ui.busy,
        )
    }

    if (showPicker) {
        val thisYear = LocalDate.now().year
        val state = rememberDatePickerState(
            initialSelectedDateMillis = ui.birthDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
            yearRange = (thisYear - 110)..thisYear,
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    enabled = state.selectedDateMillis != null,
                    onClick = {
                        state.selectedDateMillis?.let {
                            vm.setDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                        }
                        showPicker = false
                    },
                ) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Cancel") } },
        ) {
            DatePicker(state = state, showModeToggle = true)
        }
    }
}

@Composable
fun AgeBlockedScreen() {
    app.voicespace.ui.common.MessageBox(
        title = "Sorry, you can't use VoiceSpace",
        body = "Based on the information you gave, you're not eligible to use VoiceSpace.",
        icon = Icons.Outlined.CalendarMonth,
    )
}
