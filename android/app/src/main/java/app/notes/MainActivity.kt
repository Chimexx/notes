package app.notes

import android.os.Bundle
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.launch

val NotesBlue = Color(0xFF257DE0)

class MainActivity : FragmentActivity() {
    private val authLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val data = r.data
        if (r.resultCode != android.app.Activity.RESULT_OK || data == null) {
            Sync.status = "Google closed the sign-in without finishing (code ${r.resultCode}). " +
                "This usually means the Google Cloud OAuth client for app.notes and this build's SHA-1 is missing or not matching."
        } else {
            try {
                val res = Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data)
                Sync.onAuthorized(res.toGoogleSignInAccount()?.email)
            } catch (e: Exception) {
                Sync.status = "Sign-in failed: ${e.message}"
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra("screen")?.let { Nav.pending = it }
    }

    override fun onStop() {
        super.onStop()
        if (Sync.signedIn) SyncWorker.later(this)
    }

    override fun onResume() { super.onResume(); Dates.init(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.init(this)
        Sync.init(this)
        ThemeState.init(this)
        Reminders.init(this)
        ReminderAlarms.scheduleAll(this)
        Nav.pending = intent?.getStringExtra("screen")
        val allowed = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        Gate.available = { BiometricManager.from(this).canAuthenticate(allowed) == BiometricManager.BIOMETRIC_SUCCESS }
        Gate.prompt = { title, ok ->
            val bp = BiometricPrompt(
                this, ContextCompat.getMainExecutor(this),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { ok() }
                },
            )
            bp.authenticate(
                BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle("Notes").setAllowedAuthenticators(allowed).build()
            )
        }
        Sync.launchAuth = { sender -> authLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { Sync.loop(this@MainActivity) }
        }
        setContent {
            val dark = when (ThemeState.mode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
            ThemeState.isDark = dark
            val pal = if (dark) DarkPal else LightPal
            val view = LocalView.current
            SideEffect {
                val c = WindowCompat.getInsetsController(window, view)
                c.isAppearanceLightStatusBars = !dark
                c.isAppearanceLightNavigationBars = !dark
            }
            val scheme = if (dark) darkColorScheme(primary = NotesBlue, background = pal.screen, surface = pal.card)
            else lightColorScheme(primary = NotesBlue, background = pal.screen, surface = pal.card)
            MaterialTheme(colorScheme = scheme) {
                CompositionLocalProvider(
                    LocalPal provides pal,
                    LocalContentColor provides pal.text,
                    LocalTextSelectionColors provides TextSelectionColors(NotesBlue, NotesBlue.copy(alpha = 0.3f)),
                ) {
                    val blur by androidx.compose.animation.core.animateDpAsState(
                        if (Overlay.blurState.intValue > Overlay.softState.intValue) 24.dp else if (Overlay.blurState.intValue > 0) 10.dp else 0.dp, androidx.compose.animation.core.tween(240), label = "blur")
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                        androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize().blur(blur)) { NotesApp() }
                        OverlayHost()
                    }
                }
            }
        }
    }
}
