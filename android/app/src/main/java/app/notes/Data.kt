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
    val locked: Boolean = false,
    val tags: String = "",
)

/** A picture or PDF on a note. The file is stored once per [blob] (a hash of its bytes), so the same file is never kept twice. */
data class Attachment(
    val id: String, val noteId: String, val blob: String, val name: String, val mime: String,
    val size: Long, val pages: Int, val w: Int, val h: Int, val ext: String, val updated: Long,
    val deleted: Boolean = false, val ocr: String = "",
) {
    val isPdf get() = mime == "application/pdf"
    val isImage get() = mime.startsWith("image/")
    /** The file's name in Drive, which is also how a note's text points at it. */
    val file get() = "att-$blob.$ext"
}

data class Version(val at: Long, val title: String, val body: String, val device: String)

data class Notebook(val id: String, val name: String, val locked: Boolean = false, val color: Int = -1)

val PaperColors = listOf(
    0xFFDCE9EC, 0xFFFBF1CB, 0xFFE9E3F5, 0xFFDFECDD,
    0xFFDCE8FA, 0xFFF9E2DF, 0xFFFFFFFF, 0xFFF0E8DB,
).map { Color(it) }

val LabelColors = listOf(
    0xFFCF4141, 0xFFE2791B, 0xFFE8B90C, 0xFF2F9155, 0xFF257DE0, 0xFF8352C6,
).map { Color(it) }

class NotesDb(ctx: Context) : SQLiteOpenHelper(ctx, "notes.db", null, 7) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE notebooks(id TEXT PRIMARY KEY, name TEXT NOT NULL, " +
                "updated_at INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0, locked INTEGER NOT NULL DEFAULT 0, color INTEGER NOT NULL DEFAULT -1)"
        )
        db.execSQL(
            "CREATE TABLE notes(id TEXT PRIMARY KEY, title TEXT NOT NULL, body TEXT NOT NULL, " +
                "notebook_id TEXT, label INTEGER NOT NULL DEFAULT 0, paper INTEGER NOT NULL DEFAULT 0, " +
                "favorite INTEGER NOT NULL DEFAULT 0, quick INTEGER NOT NULL DEFAULT 0, " +
                "locked INTEGER NOT NULL DEFAULT 0, tags TEXT NOT NULL DEFAULT '', trashed_at INTEGER, " +
                "created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 1, " +
                "drive_id TEXT, remote_mod TEXT)"
        )
        db.execSQL("CREATE TABLE tombstones(drive_id TEXT PRIMARY KEY)")
        db.execSQL("CREATE TABLE versions(note_id TEXT NOT NULL, at INTEGER NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, device TEXT NOT NULL, PRIMARY KEY(note_id, at))")
        db.execSQL("CREATE TABLE IF NOT EXISTS attachments(id TEXT PRIMARY KEY, note_id TEXT NOT NULL, blob TEXT NOT NULL, name TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL, pages INTEGER NOT NULL DEFAULT 0, w INTEGER NOT NULL DEFAULT 0, h INTEGER NOT NULL DEFAULT 0, ext TEXT NOT NULL, updated INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0, ocr TEXT NOT NULL DEFAULT '')")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE notes ADD COLUMN drive_id TEXT")
            db.execSQL("ALTER TABLE notes ADD COLUMN remote_mod TEXT")
            db.execSQL("CREATE TABLE IF NOT EXISTS tombstones(drive_id TEXT PRIMARY KEY)")
        }
        if (oldVersion < 7) {
            try { db.execSQL("ALTER TABLE notebooks ADD COLUMN color INTEGER NOT NULL DEFAULT -1") } catch (_: Exception) {}
        }
        if (oldVersion < 3) {
            try { db.execSQL("ALTER TABLE notebooks ADD COLUMN locked INTEGER NOT NULL DEFAULT 0") } catch (_: Exception) {}
            try { db.execSQL("ALTER TABLE notes ADD COLUMN locked INTEGER NOT NULL DEFAULT 0") } catch (_: Exception) {}
        }
        if (oldVersion < 6) {
            try { db.execSQL("ALTER TABLE notes ADD COLUMN tags TEXT NOT NULL DEFAULT ''") } catch (_: Exception) {}
        }
        if (oldVersion < 5) {
            db.execSQL("CREATE TABLE IF NOT EXISTS attachments(id TEXT PRIMARY KEY, note_id TEXT NOT NULL, blob TEXT NOT NULL, name TEXT NOT NULL, mime TEXT NOT NULL, size INTEGER NOT NULL, pages INTEGER NOT NULL DEFAULT 0, w INTEGER NOT NULL DEFAULT 0, h INTEGER NOT NULL DEFAULT 0, ext TEXT NOT NULL, updated INTEGER NOT NULL, deleted INTEGER NOT NULL DEFAULT 0, ocr TEXT NOT NULL DEFAULT '')")
        }
        if (oldVersion < 4) {
            db.execSQL("CREATE TABLE IF NOT EXISTS versions(note_id TEXT NOT NULL, at INTEGER NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, device TEXT NOT NULL, PRIMARY KEY(note_id, at))")
        }
    }

    fun allNotes(): List<Note> {
        val out = ArrayList<Note>()
        readableDatabase.rawQuery(
            "SELECT id,title,body,notebook_id,label,paper,favorite,quick,trashed_at,created_at,updated_at,locked,tags " +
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
                        locked = c.getInt(11) == 1,
                        tags = c.getString(12) ?: "",
                    )
                )
            }
        }
        return out
    }

    fun save(n: Note) {
        writableDatabase.execSQL(
            "INSERT INTO notes(id,title,body,notebook_id,label,paper,favorite,quick,trashed_at,created_at,updated_at,locked,tags,dirty) " +
                "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,1) ON CONFLICT(id) DO UPDATE SET title=excluded.title, body=excluded.body, " +
                "notebook_id=excluded.notebook_id, label=excluded.label, paper=excluded.paper, favorite=excluded.favorite, " +
                "quick=excluded.quick, trashed_at=excluded.trashed_at, updated_at=excluded.updated_at, locked=excluded.locked, tags=excluded.tags, dirty=1",
            arrayOf<Any?>(
                n.id, n.title, n.body, n.notebookId, n.label, n.paper,
                if (n.favorite) 1 else 0, if (n.quick) 1 else 0, n.trashedAt, n.createdAt, n.updatedAt, if (n.locked) 1 else 0, n.tags,
            ),
        )
    }

    fun deleteNote(id: String) {
        val db = writableDatabase
        db.rawQuery("SELECT drive_id FROM notes WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) db.execSQL("INSERT OR IGNORE INTO tombstones(drive_id) VALUES(?)", arrayOf<Any?>(c.getString(0)))
        }
        db.delete("notes", "id = ?", arrayOf(id))
    }

    // ----- sync helpers -----
    data class SyncRow(val driveId: String?, val remoteMod: String?, val dirty: Boolean)

    fun syncRows(): Map<String, SyncRow> {
        val out = HashMap<String, SyncRow>()
        readableDatabase.rawQuery("SELECT id,drive_id,remote_mod,dirty FROM notes", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = SyncRow(
                if (c.isNull(1)) null else c.getString(1), if (c.isNull(2)) null else c.getString(2), c.getInt(3) == 1,
            )
        }
        return out
    }

    fun dirtyNotes(): List<Note> = allNotes().let { all ->
        val dirty = syncRows().filter { it.value.dirty }.keys
        all.filter { it.id in dirty }
    }

    fun saveFromRemote(n: Note, driveId: String?, remoteMod: String?, dirty: Boolean = false) {
        val v = ContentValues()
        v.put("id", n.id); v.put("title", n.title); v.put("body", n.body); v.put("notebook_id", n.notebookId)
        v.put("label", n.label); v.put("paper", n.paper); v.put("favorite", if (n.favorite) 1 else 0)
        v.put("quick", if (n.quick) 1 else 0); v.put("trashed_at", n.trashedAt)
        v.put("created_at", n.createdAt); v.put("updated_at", n.updatedAt); v.put("locked", if (n.locked) 1 else 0); v.put("tags", n.tags)
        v.put("dirty", if (dirty) 1 else 0); v.put("drive_id", driveId); v.put("remote_mod", remoteMod)
        writableDatabase.insertWithOnConflict("notes", null, v, SQLiteDatabase.CONFLICT_REPLACE)
        if (!dirty) snapshot(n, "mac", n.updatedAt)
    }

    fun markRemoteInfo(id: String, driveId: String, remoteMod: String) {
        writableDatabase.execSQL("UPDATE notes SET drive_id = ?, remote_mod = ? WHERE id = ?", arrayOf<Any?>(driveId, remoteMod, id))
    }

    /** Clears the dirty flag only if the note was not edited again while it was uploading. */
    fun markSynced(id: String, driveId: String, remoteMod: String, updatedAt: Long) {
        writableDatabase.execSQL(
            "UPDATE notes SET drive_id = ?, remote_mod = ?, dirty = CASE WHEN updated_at = ? THEN 0 ELSE 1 END WHERE id = ?",
            arrayOf<Any?>(driveId, remoteMod, updatedAt, id),
        )
    }

    fun isDirty(id: String): Boolean =
        readableDatabase.rawQuery("SELECT dirty FROM notes WHERE id = ?", arrayOf(id)).use { it.moveToFirst() && it.getInt(0) == 1 }

    /** Forgets where notes are in Drive, so they all go up again. Used when the Drive folder was lost or is another one. */
    fun forgetRemote(ids: Collection<String>? = null) {
        if (ids == null) { writableDatabase.execSQL("UPDATE notes SET drive_id = NULL, remote_mod = NULL, dirty = 1"); writableDatabase.execSQL("DELETE FROM tombstones") }
        else ids.forEach { writableDatabase.execSQL("UPDATE notes SET drive_id = NULL, remote_mod = NULL, dirty = 1 WHERE id = ?", arrayOf(it)) }
    }

    fun trashLocal(id: String) {
        val now = System.currentTimeMillis()
        writableDatabase.execSQL("UPDATE notes SET trashed_at = ?, updated_at = ?, drive_id = NULL, remote_mod = NULL, dirty = 1 WHERE id = ?", arrayOf<Any?>(now, now, id))
    }

    fun deleteLocalOnly(id: String) { writableDatabase.delete("notes", "id = ?", arrayOf(id)) }

    fun tombstones(): List<String> {
        val out = ArrayList<String>()
        readableDatabase.rawQuery("SELECT drive_id FROM tombstones", null).use { c -> while (c.moveToNext()) out.add(c.getString(0)) }
        return out
    }

    fun clearTombstone(driveId: String) { writableDatabase.delete("tombstones", "drive_id = ?", arrayOf(driveId)) }

    data class NbRow(val id: String, val name: String, val updated: Long, val deleted: Boolean, val locked: Boolean = false, val color: Int = -1)

    fun notebooksAll(): List<NbRow> {
        val out = ArrayList<NbRow>()
        readableDatabase.rawQuery("SELECT id,name,updated_at,deleted,locked,color FROM notebooks", null).use { c ->
            while (c.moveToNext()) out.add(NbRow(c.getString(0), c.getString(1), c.getLong(2), c.getInt(3) == 1, c.getInt(4) == 1, c.getInt(5)))
        }
        return out
    }

    fun saveNotebookRow(r: NbRow) {
        val v = ContentValues()
        v.put("id", r.id); v.put("name", r.name); v.put("updated_at", r.updated); v.put("deleted", if (r.deleted) 1 else 0); v.put("locked", if (r.locked) 1 else 0); v.put("color", r.color)
        writableDatabase.insertWithOnConflict("notebooks", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun allNotebooks(): List<Notebook> {
        val out = ArrayList<Notebook>()
        readableDatabase.rawQuery(
            "SELECT id,name,locked,color FROM notebooks WHERE deleted = 0 ORDER BY name COLLATE NOCASE", null
        ).use { c -> while (c.moveToNext()) out.add(Notebook(c.getString(0), c.getString(1), c.getInt(2) == 1, c.getInt(3))) }
        return out
    }

    fun saveNotebook(nb: Notebook) {
        val v = ContentValues()
        v.put("id", nb.id)
        v.put("name", nb.name)
        v.put("updated_at", System.currentTimeMillis())
        v.put("deleted", 0)
        v.put("locked", if (nb.locked) 1 else 0)
        v.put("color", nb.color)
        writableDatabase.insertWithOnConflict("notebooks", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---------- attachments ----------

    fun attachments(includeDeleted: Boolean = false): List<Attachment> {
        val out = ArrayList<Attachment>()
        val q = "SELECT id,note_id,blob,name,mime,size,pages,w,h,ext,updated,deleted,ocr FROM attachments" + (if (includeDeleted) "" else " WHERE deleted = 0") + " ORDER BY updated"
        readableDatabase.rawQuery(q, null).use { c ->
            while (c.moveToNext()) out.add(Attachment(
                c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getLong(5), c.getInt(6),
                c.getInt(7), c.getInt(8), c.getString(9), c.getLong(10), c.getInt(11) == 1, c.getString(12),
            ))
        }
        return out
    }

    fun saveAttachment(a: Attachment) {
        val v = ContentValues()
        v.put("id", a.id); v.put("note_id", a.noteId); v.put("blob", a.blob); v.put("name", a.name); v.put("mime", a.mime)
        v.put("size", a.size); v.put("pages", a.pages); v.put("w", a.w); v.put("h", a.h); v.put("ext", a.ext)
        v.put("updated", a.updated); v.put("deleted", if (a.deleted) 1 else 0); v.put("ocr", a.ocr)
        writableDatabase.insertWithOnConflict("attachments", null, v, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---------- version history ----------

    fun versions(noteId: String): List<Version> {
        val out = ArrayList<Version>()
        readableDatabase.rawQuery("SELECT at,title,body,device FROM versions WHERE note_id = ? ORDER BY at DESC", arrayOf(noteId)).use { c ->
            while (c.moveToNext()) out.add(Version(c.getLong(0), c.getString(1), c.getString(2), c.getString(3)))
        }
        return out
    }

    /** Keeps a copy of the note. Edits within two minutes of each other from the same device share one version. */
    fun snapshot(n: Note, device: String, at: Long = System.currentTimeMillis(), force: Boolean = false) {
        if (n.title.isEmpty() && n.body.isEmpty()) return
        val db = writableDatabase
        var last: Version? = null
        db.rawQuery("SELECT at,title,body,device FROM versions WHERE note_id = ? ORDER BY at DESC LIMIT 1", arrayOf(n.id)).use { c ->
            if (c.moveToFirst()) last = Version(c.getLong(0), c.getString(1), c.getString(2), c.getString(3))
        }
        val l = last
        if (l != null && l.title == n.title && l.body == n.body) return
        if (l != null && !force && l.device == device && at - l.at < 120_000 && at >= l.at) {
            db.execSQL("UPDATE versions SET title = ?, body = ? WHERE note_id = ? AND at = ?", arrayOf(n.title, n.body, n.id, l.at))
        } else {
            db.execSQL("INSERT OR REPLACE INTO versions(note_id, at, title, body, device) VALUES(?,?,?,?,?)", arrayOf(n.id, at, n.title, n.body, device))
        }
        db.execSQL("DELETE FROM versions WHERE at < ?", arrayOf(System.currentTimeMillis() - 30L * 24 * 3600 * 1000))
    }

    fun deleteNotebook(id: String) {
        val db = writableDatabase
        db.execSQL("UPDATE notes SET notebook_id = NULL, dirty = 1 WHERE notebook_id = ?", arrayOf(id))
        db.execSQL("UPDATE notebooks SET deleted = 1, updated_at = ? WHERE id = ?", arrayOf(System.currentTimeMillis(), id))
    }
}

object Store {
    private var db: NotesDb? = null
    fun database(): NotesDb = db!!

    var notes by mutableStateOf(emptyList<Note>())
        private set
    var notebooks by mutableStateOf(emptyList<Notebook>())
        private set
    var attachments by mutableStateOf(emptyList<Attachment>())
        private set

    fun init(ctx: Context) {
        if (db == null) {
            db = NotesDb(ctx.applicationContext)
            reload()
        }
    }

    private fun changed() {
        reload()
        Sync.kick()
    }

    fun reload() {
        val d = db ?: return
        notes = d.allNotes()
        notebooks = d.allNotebooks()
        attachments = d.attachments()
        covers = attachments.filter { it.isImage }.groupBy { it.noteId }.mapValues { it.value.first() }
    }

    /** The first picture of each note, for its card. */
    var covers by mutableStateOf(emptyMap<String, Attachment>())
        private set

    /** For drawing screens in tests, without a database. */
    internal fun show(n: List<Note>, nb: List<Notebook>, a: List<Attachment> = emptyList()) { notes = n; notebooks = nb; attachments = a; covers = a.filter { it.isImage }.associateBy { it.noteId } }

    /**
     * Pictures and files belong to a note through its list of attachments. When text that shows them is copied into
     * another note, that note gets its own entry, so deleting the first note never takes the file from the second.
     */
    fun adopt(id: String, body: String) {
        val need = blobsIn(body)
        if (need.isEmpty()) return
        val own = attachments.filter { it.noteId == id }.map { it.blob }.toSet()
        for (b in need - own) attachments.firstOrNull { it.blob == b }?.let {
            db?.saveAttachment(it.copy(id = UUID.randomUUID().toString(), noteId = id, updated = System.currentTimeMillis()))
        }
    }

    /** Gives a copied note its own hold on the first note's files that are not placed in the text. */
    fun lend(from: String, to: String) {
        val own = attachments.filter { it.noteId == to }.map { it.blob }.toSet()
        attachments.filter { it.noteId == from && it.blob !in own }.forEach { db?.saveAttachment(it.copy(id = UUID.randomUUID().toString(), noteId = to, updated = System.currentTimeMillis())) }
        changed()
    }

    /** Puts files at the end of a note's text. */
    fun place(id: String, files: List<Attachment>) {
        val n = get(id) ?: return
        if (files.isEmpty()) return
        update(n.copy(body = (listOf(n.body.trimEnd()) + files.map { mediaMark(it.name, it.file, it.isImage) }).filter { it.isNotEmpty() }.joinToString("\n") + "\n"))
    }

    /** Saves a note from outside with its own dates. Call [finish] after the last one. */
    fun bring(n: Note, files: List<Attachment>) {
        files.forEach { db?.saveAttachment(it) }
        db?.save(n)
        db?.snapshot(n, "phone", n.updatedAt)
        files.forEach { Attach.readLater(Sync.appCtx, it) }
    }
    fun finish() = changed()

    fun get(id: String): Note? = notes.firstOrNull { it.id == id }

    fun create(notebookId: String?, quick: Boolean = false): Note {
        val now = System.currentTimeMillis()
        val n = Note(
            id = UUID.randomUUID().toString(), title = "", body = "", notebookId = notebookId,
            label = 0, paper = Random.nextInt(PaperColors.size), favorite = false, quick = quick,
            trashedAt = null, createdAt = now, updatedAt = now,
        )
        db?.save(n)
        changed()
        return n
    }

    fun update(n: Note) {
        val saved = n.copy(updatedAt = System.currentTimeMillis())
        db?.save(saved)
        db?.snapshot(saved, "phone")
        adopt(saved.id, saved.body)
        changed()
    }

    fun versions(id: String): List<Version> = db?.versions(id) ?: emptyList()

    /** Brings an older version back as the current text. The text it replaces stays in the history. */
    fun restoreVersion(id: String, v: Version) {
        val cur = get(id) ?: return
        db?.snapshot(cur, "phone", force = true)
        val restored = cur.copy(title = v.title, body = v.body, updatedAt = System.currentTimeMillis())
        db?.save(restored)
        db?.snapshot(restored, "phone", at = System.currentTimeMillis() + 1, force = true)
        changed()
    }

    fun trash(id: String) {
        get(id)?.let { update(it.copy(trashedAt = System.currentTimeMillis())) }
    }

    fun restore(id: String) {
        get(id)?.let { update(it.copy(trashedAt = null)) }
    }

    fun attachmentsOf(noteId: String): List<Attachment> = attachments.filter { it.noteId == noteId }

    fun saveAttachment(a: Attachment) { db?.saveAttachment(a); changed() }

    fun removeAttachment(a: Attachment) { db?.saveAttachment(a.copy(deleted = true, updated = System.currentTimeMillis())); changed() }

    fun deleteForever(id: String) {
        attachments.filter { it.noteId == id }.forEach { db?.saveAttachment(it.copy(deleted = true, updated = System.currentTimeMillis())) }
        db?.deleteNote(id)
        changed()
    }

    fun emptyTrash() {
        notes.filter { it.trashedAt != null }.forEach { n ->
            attachments.filter { it.noteId == n.id }.forEach { db?.saveAttachment(it.copy(deleted = true, updated = System.currentTimeMillis())) }
            db?.deleteNote(n.id)
        }
        changed()
    }

    fun addNotebook(name: String): String {
        val id = UUID.randomUUID().toString()
        db?.saveNotebook(Notebook(id, name.trim(), false, kotlin.random.Random.nextInt(6)))
        changed()
        return id
    }

    fun renameNotebook(id: String, name: String) {
        val cur = notebooks.firstOrNull { it.id == id }
        db?.saveNotebook(Notebook(id, name.trim(), cur?.locked ?: false, cur?.color ?: -1))
        changed()
    }

    fun setNotebookColor(id: String, color: Int) {
        val nb = notebooks.firstOrNull { it.id == id } ?: return
        db?.saveNotebook(nb.copy(color = color))
        changed()
    }

    fun setNotebookLocked(id: String, locked: Boolean) {
        val nb = notebooks.firstOrNull { it.id == id } ?: return
        db?.saveNotebook(nb.copy(locked = locked))
        changed()
    }

    /** Moves every note of [from] into [to], then removes [from]. */
    fun mergeNotebook(from: String, to: String) {
        if (from == to) return
        notes.filter { it.notebookId == from }.forEach { update(it.copy(notebookId = to)) }
        deleteNotebook(from)
    }

    fun deleteNotebook(id: String) {
        db?.deleteNotebook(id)
        changed()
    }
}
