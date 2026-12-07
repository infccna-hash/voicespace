package app.voicespace.data

import android.util.Log
import app.voicespace.core.AppConfig
import app.voicespace.core.safeCall
import app.voicespace.core.userMessage
import app.voicespace.data.auth.AuthRepository
import app.voicespace.data.local.AgeGateStore
import app.voicespace.data.profile.ProfileRepository
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Where the user is in the app's lifecycle. Drives the top-level UI. */
sealed interface AppState {
    data object Loading : AppState
    data object NotConfigured : AppState
    data object AgeBlocked : AppState
    data object SignedOut : AppState
    data object NeedsAgeConfirmation : AppState
    data class NeedsProfile(val profile: Profile) : AppState
    data class NeedsCommunities(val profile: Profile) : AppState
    data class Ready(val profile: Profile) : AppState
    data class Error(val message: String) : AppState
}

@Singleton
class SessionManager @Inject constructor(
    private val auth: AuthRepository,
    private val profiles: ProfileRepository,
    private val ageGate: AgeGateStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val refreshTick = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<AppState> =
        if (!AppConfig.isSupabaseConfigured) MutableStateFlow(AppState.NotConfigured)
        else combine(ageGate.blocked, auth.sessionStatus, refreshTick) { blocked, status, _ -> blocked to status }
            .flatMapLatest { (blocked, status) ->
                flow {
                    when {
                        blocked -> emit(AppState.AgeBlocked)
                        status is SessionStatus.Initializing -> emit(AppState.Loading)
                        status is SessionStatus.NotAuthenticated -> emit(AppState.SignedOut)
                        else -> {
                            // Authenticated, or a refresh failure while we still hold a session.
                            emit(AppState.Loading)
                            emit(resolveSignedIn())
                        }
                    }
                }
            }
            .stateIn(scope, SharingStarted.Eagerly, AppState.Loading)

    /** Re-read the profile after something changed it (age confirmed, handle set, onboarding done). */
    fun refresh() {
        refreshTick.value++
    }

    fun signOut() {
        scope.launch { safeCall { auth.signOut() } }
    }

    private suspend fun resolveSignedIn(): AppState {
        val uid = auth.currentUserId ?: return AppState.SignedOut
        return safeCall {
            var profile = profiles.getProfile(uid) ?: run {
                // No profile: either it's being created, or the account was deleted elsewhere.
                if (!auth.accountExists()) {
                    auth.signOut()
                    return@safeCall AppState.SignedOut
                }
                error("Your profile is still being created. Try again.")
            }
            if (!profile.birthYearVerified) {
                // The person passed the age gate before creating the account: confirm it now.
                val pending = ageGate.pendingBirthDate ?: return@safeCall AppState.NeedsAgeConfirmation
                profiles.confirmAge(pending)
                ageGate.pendingBirthDate = null
                profile = profile.copy(birthYearVerified = true)
            }
            when {
                profile.handle.isNullOrBlank() -> AppState.NeedsProfile(profile)
                !profile.onboardingCompleted -> AppState.NeedsCommunities(profile)
                else -> AppState.Ready(profile)
            }
        }.getOrElse {
            Log.w("SessionManager", "Couldn't load profile", it)
            AppState.Error(it.userMessage())
        }
    }
}
