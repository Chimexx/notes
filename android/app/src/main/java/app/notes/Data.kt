package app.notes

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import java.util.UUID
import kotlin.random.Random

data class Note(
    val id: String,
    val title: String,
    val body: String,
    val notebookId: String?,
    val label: Int,          // 0 = none, 1..6 = LabelColors[label - 1]
    val paper: Int,          // index into PaperColors
    val favorite: Boolean,
    val quick: Boolean,
    val trashedAt: Long?,
    val createdAt: Long,
    val updatedAt: Long,
)

data class Notebook(val id: String, val name: String)

val PaperColors = listOf(
    0xFFDCE9EC, 0xFFFBF1CB, 0xFFE9E3F5, 0xFFDFECDD,
    0xFFDCE8FA, 0xFFF9E2DF, 0xFFF4F4F1, 0xFFF0E8DB,
).map { Color(it) }

val LabelColors = listOf(
    0xFFCF4141, 0xFFE2791B, 0xFFE8B90C, 0xFF2F9155, 0xFF257DE0, 0xFF8352C6,
).map { Color(it) }

class NotesDb(ctx: Context) : SQLiteOpenHelper(ctx, "notes.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE notebooks(id TEXT PRIMARY KEY, name TEXT NOT NULL, " +
                "updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL(
            "CREATE TABLE notes(id TEXT PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL, " +
                "notebook_id TEXT, label INTEGER NOT NULL DEFAULT 0, paper INTEGER NOT NULL DEFAULT 0, " +
                "favorite INTEGER NOT NULL DEFAULT 0, quick INTEGER NOT NULL DEFAULT 0, " +
                "locked INTEGER NOT NULL DEFAULT 0, trashed_at INTEGER, " +
                "created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 1)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun allNotes(): List<Note> {
        val out = ArrayList<Note>()
        readableDatabase.rawQuery(
            "SELECT id,title,body,notebook_id,label,paper,favorite,quick,trashed_at,created_at,updated_at " +
                "FROM notes ORDER BY updated_at DESC", null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    Note(
                        id = c.getString(0),
                        title = c.getString(1),
                        body = c.getString(2),
                        notebookId = if (c.isNull(3)) null else c.getString(3),
                        label = c.getInt(4),
                        paper = c.getInt(5),
                        favorite = c.getInt(6) == 1,
                        quick = c.getInt(7) == 1,
                        trashedAt = if (c.isNull(8)) null else c.getLong(8),
                        createdAt = c.getLong(9),
                        updatedAt = c.getLong(10),
                    )
                )
            }
        }
        return out
    }

    fun save(n: Note) {
        val v = ContentValues()
        v.put("id", n.id)
        v.put("title", n.title)
        v.put("body", n.body)
        v.put("notebook_id", n.notebookId)
        v.put("label", n.label)
        v.put("paper", n.paper)
        v.put("favorite", if (n.favorite) 1 else 0)
        v.put("quick", if (n.quick) 1 else 0)
        v.put("trashed_at", n.trashedAt)
        v.put("created_at", n.createdAt)
        v.put("updated_at", n.updatedAt)
        v.put("dirty", 1)
        writableDatabase.insertWithOnConflict("notes", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteNote(id: String) {
        writableDatabase.delete("notes", "id = ?", arrayOf(id))
    }

    fun allNotebooks(): List<Notebook> {
        val out = ArrayList<Notebook>()
        readableDatabase.rawQuery(
            "SELECT id,name FROM notebooks WHERE deleted = 0 ORDER BY name COLLATE NOCASE", null
        ).use { c -> while (c.moveToNext()) out.add(Notebook(c.getString(0), c.getString(1))) }
        return out
    }

    fun saveNotebook(nb: Notebook) {
        val v = ContentValues()
        v.put("id", nb.id)
        v.put("name", nb.name)
        v.put("updated_at", System.currentTimeMillis())
        v.put("deleted", 0)
        writableDatabase.insertWithOnConflict("notebooks", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteNotebook(id: String) {
        val db = writableDatabase
        db.execSQL("UPDATE notes SET notebook_id = NULL, dirty = 1 WHERE notebook_id = ?", arrayOf(id))
        db.execSQL("UPDATE notebooks SET deleted = 1, updated_at = ? WHERE id = ?", arrayOf(System.currentTimeMillis(), id))
    }
}

object Store {
    private var db: NotesDb? = null

    var notes by mutableStateOf(emptyList<Note>())
        private set
    var notebooks by mutableStateOf(emptyList<Notebook>())
        private set

    fun init(ctx: Context) {
        if (db == null) {
            db = NotesDb(ctx.applicationContext)
            reload()
        }
    }

    private fun reload() {
        val d = db ?: return
        notes = d.allNotes()
        notebooks = d.allNotebooks()
    }

    fun get(id: String): Note? = notes.firstOrNull { it.id == id }

    fun create(notebookId: String?, quick: Boolean = false): Note {
        val now = System.currentTimeMillis()
        val n = Note(
            id = UUID.randomUUID().toString(), title = "", body = "", notebookId = notebookId,
            label = 0, paper = Random.nextInt(PaperColors.size), favorite = false, quick = quick,
            trashedAt = null, createdAt = now, updatedAt = now,
        )
        db?.save(n)
        reload()
        return n
    }

    fun update(n: Note) {
        db?.save(n.copy(updatedAt = System.currentTimeMillis()))
        reload()
    }

    fun trash(id: String) {
        get(id)?.let { update(it.copy(trashedAt = System.currentTimeMillis())) }
    }

    fun restore(id: String) {
        get(id)?.let { update(it.copy(trashedAt = null)) }
    }

    fun deleteForever(id: String) {
        db?.deleteNote(id)
        reload()
    }

    fun emptyTrash() {
        notes.filter { it.trashedAt != null }.forEach { db?.deleteNote(it.id) }
        reload()
    }

    fun addNotebook(name: String) {
        db?.saveNotebook(Notebook(UUID.randomUUID().toString(), name.trim()))
        reload()
    }

    fun deleteNotebook(id: String) {
        db?.deleteNotebook(id)
        reload()
    }
}
