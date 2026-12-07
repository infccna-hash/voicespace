package app.voicespace.data.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import app.voicespace.core.AppConfig
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.security.MessageDigest
import java.util.UUID

data class GoogleIdToken(val idToken: String, val rawNonce: String)

class GoogleSignInCancelled : Exception("Sign-in cancelled")

/**
 * Shows the Google account picker via Credential Manager and returns an ID token for Supabase.
 * Supabase receives the raw nonce; Google receives its SHA-256 hash.
 *
 * @param activityContext must be an Activity context so the system UI can attach to it.
 */
suspend fun requestGoogleIdToken(activityContext: Context): GoogleIdToken {
    check(AppConfig.isGoogleConfigured) { "Google sign-in isn't configured in this build." }
    val rawNonce = UUID.randomUUID().toString()
    val hashedNonce = MessageDigest.getInstance("SHA-256")
        .digest(rawNonce.toByteArray())
        .joinToString("") { "%02x".format(it) }

    val option = GetSignInWithGoogleOption.Builder(AppConfig.googleWebClientId)
        .setNonce(hashedNonce)
        .build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()

    val credential = try {
        CredentialManager.create(activityContext).getCredential(activityContext, request).credential
    } catch (e: GetCredentialCancellationException) {
        throw GoogleSignInCancelled()
    }

    if (credential is CustomCredential &&
        credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
    ) {
        return GoogleIdToken(GoogleIdTokenCredential.createFrom(credential.data).idToken, rawNonce)
    }
    error("Unexpected credential type from Google")
}
