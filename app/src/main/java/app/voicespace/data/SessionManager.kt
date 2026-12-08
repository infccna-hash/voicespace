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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val auth: AuthRepository,
    private val profiles: ProfileRepository,
    private val ageGate: AgeGateStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val refreshTick = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<AppState> =
        if (!AppConfig.isSupabaseConfigured) MutableStateFlow(AppState.NotConfigured)
        else combine(
            ageGate.blocked,
            // Only *who* is signed in matters here. The login token is renewed when the app comes
            // back to the front and about every hour; each renewal is a new Authenticated status.
            // Reacting to those rebuilt the whole app (back to For You, drafts lost), and a failed
            // renewal while offline showed an error screen. Now they're ignored.
            auth.sessionStatus.map { it.who() }.distinctUntilChanged(),
            refreshTick,
        ) { blocked, who, _ -> blocked to who }
            .flatMapLatest { (blocked, who) ->
                flow {
                    when {
                        blocked -> emit(AppState.AgeBlocked)
                        who == Who.Starting -> emit(AppState.Loading)
                        who == Who.Nobody -> {
                            // Signed out or account deleted: an unfinished post's recording goes too.
                            withContext(app.voicespace.ui.record.DraftStore.io) { runCatching { app.voicespace.ui.record.DraftStore(context).clear() } }
                            emit(AppState.SignedOut)
                        }
                        who is Who.User && who.id != null -> {
                            // An unfinished post left too long (or by someone else) goes, even if Record is never opened.
                            withContext(app.voicespace.ui.record.DraftStore.io) {
                                runCatching { app.voicespace.ui.record.DraftStore(context).dropIfStale(who.id) }
                            }
                            if (state.value !is AppState.Ready) emit(AppState.Loading)
                            emit(resolveSignedIn(who.id))
                        }
                        // Opened offline with an expired login: the library keeps retrying, and
                        // the app carries on as soon as it gets through.
                        else -> emit(AppState.Error("You're offline. Check your connection and try again."))
                    }
                }
            }
            .stateIn(scope, SharingStarted.Eagerly, AppState.Loading)

    /** Who the session belongs to, ignoring token renewals. */
    private sealed interface Who {
        data object Starting : Who
        data object Nobody : Who
        data class User(val id: String?) : Who
    }

    /** The last person seen signed in. A failed renewal (offline) is still them. */
    @Volatile private var lastUserId: String? = null

    private fun SessionStatus.who(): Who = when (this) {
        is SessionStatus.Initializing -> Who.Starting
        is SessionStatus.NotAuthenticated -> Who.Nobody.also { lastUserId = null }
        is SessionStatus.Authenticated -> Who.User(session.user?.id ?: auth.currentUserId).also { if (it.id != null) lastUserId = it.id }
        // RefreshFailure: the login ran out while offline. The library has no user to give us
        // then, so it's whoever was signed in a moment ago.
        else -> Who.User(lastUserId)
    }

    /** Re-read the profile after something changed it (age confirmed, handle set, onboarding done). */
    fun refresh() {
        refreshTick.value++
    }

    fun signOut() {
        scope.launch { safeCall { auth.signOut() } }
    }

    private suspend fun resolveSignedIn(uid: String): AppState {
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
