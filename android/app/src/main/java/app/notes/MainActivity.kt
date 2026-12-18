package app.notes

import android.os.Bundle
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

val NotesBlue = Color(0xFF257DE0)
val Ink = Color(0xFF1B1F24)
val Screen = Color(0xFF0E1116)

class MainActivity : ComponentActivity() {
    private val authLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        try {
            val res = Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(r.data!!)
            Sync.onAuthorized(res.toGoogleSignInAccount()?.email)
        } catch (e: Exception) {
            Sync.status = "Sign-in cancelled"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.init(this)
        Sync.init(this)
        Sync.launchAuth = { sender -> authLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { Sync.loop(this@MainActivity) }
        }
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = NotesBlue,
                    background = Screen,
                    surface = Color(0xFF161B22),
                )
            ) {
                CompositionLocalProvider(
                    LocalTextSelectionColors provides TextSelectionColors(NotesBlue, NotesBlue.copy(alpha = 0.3f))
                ) { NotesApp() }
            }
        }
    }
}
