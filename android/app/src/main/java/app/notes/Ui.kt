package app.notes

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/** Which screen is showing: home, editor:<id>, search, trash, settings. */
@Composable
fun NotesApp() {
    var screen by rememberSaveable { mutableStateOf("home") }
    var unlocked by remember { mutableStateOf<String?>(null) }
    fun open(id: String) {
        val n = Store.get(id)
        if (n != null && Gate.isLocked(n)) Gate.require("Unlock note") { unlocked = id; screen = "editor:$id" }
        else { unlocked = id; screen = "editor:$id" }
    }
    val signIn = !Sync.signedIn

    // Notes stay in the trash for 30 days, then they go for good.
    LaunchedEffect(Unit) {
        val cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
        Store.notes.filter { (it.trashedAt ?: Long.MAX_VALUE) < cutoff }.forEach { Store.deleteForever(it.id) }
    }

    if (signIn && (screen == "home" || screen == "settings")) {
        SignInScreen()
        return
    }

    // A notification or widget can ask for a particular screen.
    LaunchedEffect(Nav.pending) {
        Nav.pending?.let { p -> Nav.pending = null; if (p.startsWith("note:")) open(p.removePrefix("note:")) else screen = p }
    }

    BackHandler(enabled = screen != "home") { screen = "home" }
    when {
        screen.startsWith("editor:") -> {
            val id = screen.removePrefix("editor:")
            val n = Store.get(id)
            // A locked note never opens without the unlock having happened in this session.
            if (n == null || (Gate.isLocked(n) && unlocked != id)) screen = "home" else Editor(id, onHistory = { screen = "history:$id" }) { screen = "home" }
        }
        screen.startsWith("history:") -> {
            val id = screen.removePrefix("history:")
            HistoryScreen(id) { screen = "editor:$id" }
        }
        screen == "search" -> SearchScreen(onBack = { screen = "home" }, onOpen = { open(it) })
        screen == "trash" -> TrashScreen { screen = "home" }
        screen == "reminders" -> RemindersScreen(onOpenNote = { open(it) }) { screen = "home" }
        screen == "settings" -> SettingsScreen { screen = "home" }
        else -> Home(
            onOpen = { open(it) },
            onSearch = { screen = "search" },
            onTrash = { screen = "trash" },
            onSettings = { screen = "settings" },
            onReminders = { screen = "reminders" },
        )
    }
}

/** A screen another part of the app (a notification, a widget) wants opened next. */
object Nav {
    var pending by androidx.compose.runtime.mutableStateOf<String?>(null)
}
