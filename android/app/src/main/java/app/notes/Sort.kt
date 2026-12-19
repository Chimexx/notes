package app.notes

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class NoteSort(val label: String, val byTitle: Boolean = false, val created: Boolean = false, val ascending: Boolean = false) {
    ModifiedNew("Date modified, newest first"),
    ModifiedOld("Date modified, oldest first", ascending = true),
    CreatedNew("Date created, newest first", created = true),
    CreatedOld("Date created, oldest first", created = true, ascending = true),
    TitleAZ("Title, A to Z", byTitle = true, ascending = true),
    TitleZA("Title, Z to A", byTitle = true);

    fun key(n: Note): Long = if (created) n.createdAt else n.updatedAt

    fun sort(list: List<Note>): List<Note> {
        val c: Comparator<Note> =
            if (byTitle) compareBy(String.CASE_INSENSITIVE_ORDER) { it.title.ifBlank { "Untitled" } }
            else compareBy { key(it) }
        return list.sortedWith(if (ascending) c else c.reversed())
    }
}

enum class ViewMode(val label: String, val columns: Int, val glyph: G) {
    LargeGrid("Large grid", 2, G.GridLarge), SmallGrid("Small grid", 3, G.GridSmall),
    List("List", 1, G.ListCard), SimpleList("Simple list", 1, G.ListThumb)
}

object SortState {
    var view by mutableStateOf(ViewMode.SmallGrid)
        private set

    var mode by mutableStateOf(NoteSort.ModifiedNew)
        private set
    private var prefs: android.content.SharedPreferences? = null

    fun init(ctx: Context) {
        prefs = ctx.applicationContext.getSharedPreferences("sort", Context.MODE_PRIVATE)
        mode = NoteSort.values().firstOrNull { it.name == prefs?.getString("mode", null) } ?: NoteSort.ModifiedNew
        view = ViewMode.values().firstOrNull { it.name == prefs?.getString("view", null) } ?: ViewMode.SmallGrid
    }

    fun set(m: NoteSort) {
        mode = m
        prefs?.edit()?.putString("mode", m.name)?.apply()
    }

    fun chooseView(v: ViewMode) {
        view = v
        prefs?.edit()?.putString("view", v.name)?.apply()
    }
}
