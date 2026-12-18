package app.notes

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

data class Pal(
    val screen: Color, val panel: Color, val chip: Color, val text: Color,
    val muted: Color, val divider: Color, val glass: Color, val dark: Boolean,
)

val DarkPal = Pal(
    screen = Color(0xFF0E1116), panel = Color(0xFF171C23), chip = Color(0xFF232A33), text = Color.White,
    muted = Color(0xFFB8C0CC), divider = Color(0xFF2E3640), glass = Color(0xE6151A20), dark = true,
)
val LightPal = Pal(
    screen = Color(0xFFF3F5F8), panel = Color(0xFFFFFFFF), chip = Color(0xFFE6EAF1), text = Color(0xFF1C2430),
    muted = Color(0xFF586273), divider = Color(0xFFD5DBE5), glass = Color(0xE8FFFFFF), dark = false,
)

val LocalPal = staticCompositionLocalOf { DarkPal }

/** mode: 0 = follow the system, 1 = light, 2 = dark. */
object ThemeState {
    var mode by mutableStateOf(0)
    var isDark by mutableStateOf(true)
    private var prefs: android.content.SharedPreferences? = null

    fun init(ctx: Context) {
        prefs = ctx.applicationContext.getSharedPreferences("theme", Context.MODE_PRIVATE)
        mode = prefs?.getInt("mode", 0) ?: 0
    }

    fun set(m: Int) {
        mode = m
        prefs?.edit()?.putInt("mode", m)?.apply()
    }
}
