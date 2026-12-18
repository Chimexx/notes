package app.notes

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/** Which screen is showing: home, editor:<id>, search, trash, settings. */
@Composable
fun NotesApp() {
    var screen by rememberSaveable { mutableStateOf("home") }
    val signIn = !Sync.signedIn && !ThemeState.skippedSignIn

    // Notes stay in the trash for 30 days, then they go for good.
    LaunchedEffect(Unit) {
        val cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
        Store.notes.filter { (it.trashedAt ?: Long.MAX_VALUE) < cutoff }.forEach { Store.deleteForever(it.id) }
    }

    if (signIn && screen == "home") {
        SignInScreen(onSkip = { ThemeState.skipSignIn() })
        return
    }

    BackHandler(enabled = screen != "home") { screen = "home" }
    when {
        screen.startsWith("editor:") -> {
            val id = screen.removePrefix("editor:")
            if (Store.get(id) == null) screen = "home" else Editor(id) { screen = "home" }
        }
        screen == "search" -> SearchScreen(onBack = { screen = "home" }, onOpen = { screen = "editor:$it" })
        screen == "trash" -> TrashScreen { screen = "home" }
        screen == "settings" -> SettingsScreen { screen = "home" }
        else -> Home(
            onOpen = { screen = "editor:$it" },
            onSearch = { screen = "search" },
            onTrash = { screen = "trash" },
            onSettings = { screen = "settings" },
        )
    }
}
