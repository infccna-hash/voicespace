package app.voicespace.core

import app.voicespace.BuildConfig

/** Build-time configuration injected from local.properties (see .env.example). */
object AppConfig {
    val supabaseUrl: String = BuildConfig.SUPABASE_URL
    val supabaseKey: String = BuildConfig.SUPABASE_ANON_KEY
    val googleWebClientId: String = BuildConfig.GOOGLE_WEB_CLIENT_ID

    val isSupabaseConfigured: Boolean
        get() = supabaseUrl.startsWith("https://") && supabaseKey.isNotBlank()

    val isGoogleConfigured: Boolean get() = googleWebClientId.isNotBlank()

    const val DEEPLINK_SCHEME = "voicespace"
    const val DEEPLINK_HOST = "login-callback"
}
