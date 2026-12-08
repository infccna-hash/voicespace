package app.voicespace.ui.onboarding

import android.util.Patterns
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.voicespace.core.AppConfig
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.auth.GoogleIdToken
import app.voicespace.data.auth.GoogleSignInCancelled
import app.voicespace.data.auth.SignUpResult
import app.voicespace.data.auth.requestGoogleIdToken
import app.voicespace.ui.common.MessageBox
import app.voicespace.ui.common.PrimaryButton
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

const val PASSWORD_MIN = 8

data class AuthUi(
    val busy: Boolean = false,
    val error: String? = null,
    val info: String? = null,
    val confirmEmailSentTo: String? = null,
)

@HiltViewModel
class AuthViewModel @Inject constructor(private val auth: AuthRepository) : ViewModel() {
    private val _ui = MutableStateFlow(AuthUi())
    val ui = _ui.asStateFlow()

    // On success the session flow moves the app on; nothing to navigate here.
    fun submit(signUp: Boolean, email: String, password: String) = run {
        if (signUp) {
            when (val r = auth.signUp(email.trim(), password)) {
                SignUpResult.SignedIn -> Unit
                is SignUpResult.ConfirmEmail -> _ui.update { it.copy(confirmEmailSentTo = r.email) }
            }
        } else {
            auth.signIn(email.trim(), password)
        }
    }

    fun google(token: GoogleIdToken) = run { auth.signInWithGoogle(token) }

    fun resetPassword(email: String) = run {
        auth.sendPasswordReset(email.trim())
        _ui.update { it.copy(info = "If an account exists for that email, we sent a reset link.") }
    }

    fun showError(message: String) = _ui.update { it.copy(error = message, busy = false) }

    private fun run(block: suspend () -> Unit) {
        _ui.update { it.copy(busy = true, error = null, info = null) }
        viewModelScope.launch {
            safeCall { block() }
                .onSuccess { _ui.update { it.copy(busy = false) } }
                .onFailure { e -> _ui.update { it.copy(busy = false, error = e.userMessage()) } }
        }
    }
}

@Composable
fun AuthScreen(
    initialSignUp: Boolean,
    onBack: () -> Unit,
    onNeedAgeGate: () -> Unit,
    vm: AuthViewModel = hiltViewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val signUp = initialSignUp
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    ui.confirmEmailSentTo?.let { sentTo ->
        MessageBox(
            title = "Check your email",
            body = "We sent a confirmation link to $sentTo. Open it on this phone to finish signing up.",
            icon = Icons.Outlined.MarkEmailRead,
            actionLabel = "Back",
            onAction = onBack,
        )
        return
    }

    val emailValid = Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    val passwordValid = password.length >= PASSWORD_MIN

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
    ) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Spacer(Modifier.height(16.dp))
        Text(if (signUp) "Create your account" else "Welcome back", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            if (signUp) "Your real name is never shown. You'll pick a handle next."
            else "Sign in to pick up where you left off.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(28.dp))

        if (AppConfig.isGoogleConfigured) {
            OutlinedButton(
                onClick = {
                    scope.launch {
                        safeCall { requestGoogleIdToken(context) }
                            .onSuccess(vm::google)
                            .onFailure { if (it !is GoogleSignInCancelled) vm.showError(it.userMessage()) }
                    }
                },
                enabled = !ui.busy,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text("Continue with Google") }
            Row(Modifier.padding(vertical = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                HorizontalDivider(Modifier.weight(1f))
                Text("or", Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                HorizontalDivider(Modifier.weight(1f))
            }
        }

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text("Email") },
            singleLine = true,
            isError = email.isNotBlank() && !emailValid,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            supportingText = if (signUp) {
                { Text("At least $PASSWORD_MIN characters") }
            } else null,
            visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showPassword = !showPassword }) {
                    Icon(
                        if (showPassword) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        if (showPassword) "Hide password" else "Show password",
                    )
                }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
        )

        ui.error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.error)
        }
        ui.info?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, color = MaterialTheme.colorScheme.tertiary)
        }
        Spacer(Modifier.height(20.dp))
        PrimaryButton(
            if (signUp) "Create account" else "Sign in",
            onClick = { vm.submit(signUp, email, password) },
            enabled = emailValid && (passwordValid || !signUp) && password.isNotEmpty(),
            loading = ui.busy,
        )

        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Spacer(Modifier.height(8.dp))
            if (!signUp) {
                TextButton(onClick = { vm.resetPassword(email) }, enabled = emailValid && !ui.busy) {
                    Text("Forgot password?")
                }
                TextButton(onClick = onNeedAgeGate) { Text("New here? Create an account") }
            }
            if (signUp) {
                Text(
                    "By creating an account you agree to the Terms of Use and Community Guidelines, " +
                        "and confirm you've read the Privacy Policy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(320.dp),
                )
                var reading by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<app.voicespace.ui.legal.LegalDoc?>(null) }
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.Center, modifier = Modifier.width(320.dp)) {
                    app.voicespace.ui.legal.LegalDoc.entries.forEach { d -> TextButton(onClick = { reading = d }) { Text(d.title) } }
                }
                reading?.let { d ->
                    androidx.compose.ui.window.Dialog(
                        onDismissRequest = { reading = null },
                        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
                    ) {
                        androidx.compose.material3.Surface(Modifier.fillMaxSize()) { app.voicespace.ui.legal.LegalScreen(d, onBack = { reading = null }) }
                    }
                }
            }
        }
    }
}
