package app.notes

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Every colour comes from the design: the dark screens (Main, Menu, Search, Trash, Settings) and the light home. */
data class Pal(
    val dark: Boolean,
    val screen: Color,
    val text: Color,
    val muted: Color,
    val glass: Color,       // floating pills and bars
    val glassMenu: Color,   // menus and sheets: nearly solid, so text on them stays readable
    val glassBorder: Color,
    val shadow: Color,
    val card: Color,        // list rows, settings groups
    val btn: Color,         // small pill buttons on cards
    val btnSoft: Color,     // "Manage folders"
    val accent: Color,      // selected "All" outline, icons on cards
    val divider: Color,
    val count: Color,       // counts in the menu
    val lockedPaper: Color,
    val selected: Color,    // selected menu row
    val danger: Color,
)

val DarkPal = Pal(
    dark = true,
    screen = Color(0xFF000000), text = Color(0xFFFFFFFF), muted = Color(0xFFA9B1BE),
    glass = Color(0x9E1C212A), glassMenu = Color(0xE01C212A), glassBorder = Color(0x2BFFFFFF), shadow = Color(0x57000000),
    card = Color(0xFF1E232B), btn = Color(0xFF39414E), btnSoft = Color(0x24FFFFFF), accent = Color(0xFF8CC0F7),
    divider = Color(0x59A9B1BE), count = Color(0xFFD5DAE3), lockedPaper = Color(0xFF272D37),
    selected = Color(0x61257DE0), danger = Color(0xFFFF9C94),
)

val LightPal = Pal(
    dark = false,
    screen = Color(0xFFF3F5F8), text = Color(0xFF1C2430), muted = Color(0xFF586273),
    glass = Color(0xADFFFFFF), glassMenu = Color(0xE0FFFFFF), glassBorder = Color(0xD9FFFFFF), shadow = Color(0x24000000),
    card = Color(0xFFFFFFFF), btn = Color(0xFFE6EAF1), btnSoft = Color(0x1A1C2430), accent = Color(0xFF257DE0),
    divider = Color(0x59586273), count = Color(0xFF586273), lockedPaper = Color(0xFFD9DEE7),
    selected = Color(0x29257DE0), danger = Color(0xFFCF4141),
)

/** Glass used on the editor's paper, which is always light. */
val PaperGlass = LightPal

val LocalPal = staticCompositionLocalOf { DarkPal }

/** mode: 0 = follow the system, 1 = light, 2 = dark. */
object ThemeState {
    var mode by mutableStateOf(0)
    var isDark by mutableStateOf(true)
    var skippedSignIn by mutableStateOf(false)
    private var prefs: android.content.SharedPreferences? = null

    fun init(ctx: Context) {
        prefs = ctx.applicationContext.getSharedPreferences("theme", Context.MODE_PRIVATE)
        mode = prefs?.getInt("mode", 0) ?: 0
        SortState.init(ctx)
        Dates.init(ctx)
        skippedSignIn = prefs?.getBoolean("skipped_sign_in", false) ?: false
    }

    fun set(m: Int) {
        mode = m
        prefs?.edit()?.putInt("mode", m)?.apply()
    }

    fun skipSignIn() {
        skippedSignIn = true
        prefs?.edit()?.putBoolean("skipped_sign_in", true)?.apply()
    }
}
