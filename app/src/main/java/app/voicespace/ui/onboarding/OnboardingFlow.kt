package app.voicespace.ui.onboarding

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable

@Serializable private object WelcomeRoute
@Serializable private object AgeGateRoute
@Serializable private data class AuthRoute(val signUp: Boolean)

/** Signed-out flow: welcome → age gate → sign up, or welcome → sign in. */
@Composable
fun OnboardingFlow() {
    val nav = rememberNavController()
    NavHost(nav, startDestination = WelcomeRoute) {
        composable<WelcomeRoute> {
            WelcomeScreen(
                onGetStarted = { nav.navigate(AgeGateRoute) },
                onSignIn = { nav.navigate(AuthRoute(signUp = false)) },
            )
        }
        composable<AgeGateRoute> {
            AgeGateScreen(
                afterSignIn = false,
                onPassed = {
                    nav.navigate(AuthRoute(signUp = true)) { popUpTo(WelcomeRoute) }
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable<AuthRoute> { entry ->
            val route = entry.toRoute<AuthRoute>()
            AuthScreen(
                initialSignUp = route.signUp,
                onBack = { nav.popBackStack() },
                // Switching to sign-up from sign-in still has to go through the age gate.
                onNeedAgeGate = { nav.navigate(AgeGateRoute) { popUpTo(WelcomeRoute) } },
            )
        }
    }
}
