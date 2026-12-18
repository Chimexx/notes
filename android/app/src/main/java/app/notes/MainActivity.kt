package app.notes

import android.os.Bundle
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.init(this)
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
