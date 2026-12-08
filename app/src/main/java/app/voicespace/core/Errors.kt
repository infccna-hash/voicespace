package app.voicespace.core

import io.github.jan.supabase.auth.exception.AuthErrorCode
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.exceptions.HttpRequestException
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import kotlinx.coroutines.CancellationException

/** Turns backend errors into something we can show a user. */
fun Throwable.userMessage(): String = when (this) {
    is PostgrestRestException -> when {
        code == "23505" -> "That name is already taken."
        message?.contains("age_requirement_not_met") == true -> "You must be 13 or older to use VoiceSpace."
        code == "42501" -> "You don't have permission to do that."
        code == "23514" -> "The server refused this (it didn't pass a check). Update the app, or tell us if it keeps happening."
        else -> "Something went wrong. Please try again."
    }
    is AuthRestException -> when (errorCode) {
        AuthErrorCode.InvalidCredentials -> "Wrong email or password."
        AuthErrorCode.EmailExists, AuthErrorCode.UserAlreadyExists -> "An account with this email already exists. Try signing in."
        AuthErrorCode.EmailNotConfirmed -> "Please confirm your email first. Check your inbox for the link."
        AuthErrorCode.WeakPassword -> "That password is too weak. Try a longer one."
        AuthErrorCode.EmailAddressInvalid -> "That email address doesn't look right."
        AuthErrorCode.EmailAddressNotAuthorized -> "We can't send email to that address right now."
        AuthErrorCode.SignupDisabled -> "Sign-ups are closed right now."
        AuthErrorCode.OverRequestRateLimit, AuthErrorCode.OverEmailSendRateLimit ->
            "Too many attempts. Please wait a few minutes and try again."
        // The server's own sentence, without the "code_name" the library appends after a colon.
        else -> errorDescription.substringBeforeLast(": ").ifBlank { "Something went wrong. Please try again." }
    }
    is HttpRequestException -> "Can't reach VoiceSpace. Check your connection."
    is OutOfMemoryError -> "Your phone ran out of memory. Try a shorter clip, or close other apps."
    else -> message?.takeIf { it.length < 160 } ?: "Something went wrong. Please try again."
}

/** runCatching that doesn't swallow coroutine cancellation. */
inline fun <T> safeCall(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}
