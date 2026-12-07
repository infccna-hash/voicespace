package app.voicespace.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.voicespace.data.AppState
import app.voicespace.ui.common.LoadingBox
import app.voicespace.ui.common.MessageBox
import app.voicespace.ui.main.MainScaffold
import app.voicespace.ui.onboarding.AgeBlockedScreen
import app.voicespace.ui.onboarding.AgeGateScreen
import app.voicespace.ui.onboarding.OnboardingFlow
import app.voicespace.ui.onboarding.PickCommunitiesScreen
import app.voicespace.ui.profile.EditProfileScreen
import app.voicespace.ui.session.SessionViewModel

/** Chooses the top-level experience from the session state. */
@Composable
fun AppRoot(vm: SessionViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize()) {
        // Crossfade on the state's type so data updates inside a state don't re-animate.
        AnimatedContent(
            targetState = state,
            contentKey = { it::class },
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "app-state",
        ) { s ->
            when (s) {
                AppState.Loading -> LoadingBox()
                AppState.NotConfigured -> MessageBox(
                    title = "Backend not configured",
                    body = "Add SUPABASE_URL and SUPABASE_ANON_KEY to local.properties and rebuild. See .env.example.",
                    icon = Icons.Outlined.Settings,
                )
                AppState.AgeBlocked -> AgeBlockedScreen()
                AppState.SignedOut -> OnboardingFlow()
                AppState.NeedsAgeConfirmation -> AgeGateScreen(afterSignIn = true, onPassed = {})
                is AppState.NeedsProfile -> EditProfileScreen(onboarding = true, onDone = vm::refresh)
                is AppState.NeedsCommunities -> PickCommunitiesScreen(onDone = vm::refresh)
                is AppState.Ready -> MainScaffold()
                is AppState.Error -> MessageBox(
                    title = "Couldn't load your account",
                    body = s.message,
                    icon = Icons.Outlined.CloudOff,
                    actionLabel = "Try again",
                    onAction = vm::refresh,
                    secondaryLabel = "Sign out",
                    onSecondary = vm::signOut,
                )
            }
        }
    }
}
