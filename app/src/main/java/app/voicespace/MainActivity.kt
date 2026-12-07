package app.voicespace

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import app.voicespace.core.AppConfig
import app.voicespace.ui.AppRoot
import app.voicespace.ui.theme.VoiceSpaceTheme
import dagger.hilt.android.AndroidEntryPoint
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.handleDeeplinks
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var supabase: SupabaseClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Rift is always dark: light status/navigation bar icons everywhere.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        handleAuthLink(intent)
        setContent {
            VoiceSpaceTheme { AppRoot() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleAuthLink(intent)
    }

    /** Email confirmation and password-reset links come back as voicespace://login-callback. */
    private fun handleAuthLink(intent: Intent?) {
        if (intent?.data?.scheme == AppConfig.DEEPLINK_SCHEME && AppConfig.isSupabaseConfigured) {
            supabase.handleDeeplinks(intent)
        }
    }
}
