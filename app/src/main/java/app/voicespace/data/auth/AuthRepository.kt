package app.voicespace.data.auth

import app.voicespace.core.AppConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.SignOutScope
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Google
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.providers.builtin.IDToken
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.functions.functions
import io.ktor.http.isSuccess
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SignUpResult {
    data object SignedIn : SignUpResult
    data class ConfirmEmail(val email: String) : SignUpResult
}

@Singleton
class AuthRepository @Inject constructor(private val supabase: SupabaseClient) {

    val sessionStatus: StateFlow<SessionStatus> get() = supabase.auth.sessionStatus

    val currentUserId: String? get() = supabase.auth.currentUserOrNull()?.id

    fun requireUserId(): String = currentUserId ?: error("Not signed in")

    suspend fun signUp(email: String, password: String): SignUpResult {
        supabase.auth.signUpWith(Email, redirectUrl = "${AppConfig.DEEPLINK_SCHEME}://${AppConfig.DEEPLINK_HOST}") {
            this.email = email
            this.password = password
        }
        // With email confirmation on, no session exists until the link is opened.
        return if (supabase.auth.currentSessionOrNull() != null) SignUpResult.SignedIn
        else SignUpResult.ConfirmEmail(email)
    }

    suspend fun signIn(email: String, password: String) {
        supabase.auth.signInWith(Email) {
            this.email = email
            this.password = password
        }
    }

    suspend fun signInWithGoogle(token: GoogleIdToken) {
        supabase.auth.signInWith(IDToken) {
            idToken = token.idToken
            provider = Google
            nonce = token.rawNonce
        }
    }

    suspend fun sendPasswordReset(email: String) {
        supabase.auth.resetPasswordForEmail(email, redirectUrl = "${AppConfig.DEEPLINK_SCHEME}://${AppConfig.DEEPLINK_HOST}")
    }

    suspend fun signOut() {
        // Local first: works offline and when the account no longer exists on the server.
        runCatching { supabase.auth.signOut() }.onFailure { supabase.auth.signOut(SignOutScope.LOCAL) }
    }

    /**
     * False only when the server says this session's account is gone (deleted, or banned),
     * not on network errors, so a flaky connection never signs anyone out.
     */
    suspend fun accountExists(): Boolean = try {
        supabase.auth.retrieveUserForCurrentSession(updateSession = true)
        true
    } catch (e: io.github.jan.supabase.exceptions.RestException) {
        e.statusCode !in setOf(401, 403, 404)
    }

    /** Deletes the account and all its data server-side, then clears the local session. */
    suspend fun deleteAccount() {
        val response = supabase.functions.invoke("delete-account")
        check(response.status.isSuccess()) { "Account deletion failed (${response.status.value})" }
        supabase.auth.signOut(SignOutScope.LOCAL)
    }
}
