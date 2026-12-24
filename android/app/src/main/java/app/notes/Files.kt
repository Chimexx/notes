package app.notes

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.random.Random

/** Notes in and out of the app as Markdown files, through the system file picker. The format itself is in Exchange.kt. */
object MdFiles {
    class Result(val notes: Int, val files: Int, val skipped: Int = 0, val missing: Int = 0) {
        private fun n(k: Int, one: String) = "$k $one" + if (k == 1) "" else "s"
        fun exported() = "Exported ${n(notes, "note")}" + (if (files > 0) " and ${n(files, "file")}" else "") + if (missing > 0) ". ${n(missing, "file")} could not be downloaded" else ""
        fun imported() = (if (notes == 0 && skipped > 0) "Nothing new to import" else "Imported ${n(notes, "note")}" + if (files > 0) " and ${n(files, "file")}" else "") +
            (if (skipped > 0 && notes > 0) ", ${n(skipped, "copy").replace("copys", "copies")} skipped" else "") + if (missing > 0) ". ${n(missing, "linked file")} not found" else ""
    }

    /** For sharing as text: the title, then the words, with pictures and files as their names. */
    fun textOf(n: Note): String {
        val body = parseMd(n.body).joinToString("\n") { l -> mediaOn(n.body, l)?.takeIf { it.blob != null }?.let { "[${it.name}]" } ?: n.body.substring(l.start, l.end) }
        return listOf(n.title.trim(), body.trim()).filter { it.isNotEmpty() }.joinToString("\n\n")
    }

    private fun titleOf(n: Note) = n.title.ifBlank { plainPreview(n.body).lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: "Untitled" }

    /**
     * Writes a folder that Obsidian and other Markdown apps can open as it is: the app's folders become folders, and each
     * has an "attachments" folder for its notes' pictures and files.
     */
    suspend fun export(ctx: Context, tree: Uri, notes: List<Note>): Result = withContext(Dispatchers.IO) {
        val cr = ctx.contentResolver
        val top = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        fun folder(parent: Uri, name: String): Uri? = DocumentsContract.createDocument(cr, parent, DocumentsContract.Document.MIME_TYPE_DIR, name)
        var done = 0; var files = 0; var missing = 0
        val lone = notes.size == 1 && allFiles(notes[0]).isEmpty()
        val root = if (lone) top else folder(top, "Notes " + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HHmm"))) ?: return@withContext Result(0, 0)
        val folderNames = HashSet<String>().apply { add("attachments") }
        for ((nb, list) in notes.groupBy { n -> Store.notebooks.firstOrNull { it.id == n.notebookId } }) {
            val dir = if (nb == null || lone) root else folder(root, freeName(safeFileName(nb.name), "", folderNames)) ?: continue
            val used = HashSet<String>()
            val usedFiles = HashSet<String>()
            val written = HashMap<String, String>()   // blob to its name in this folder's attachments
            var attDir: Uri? = null
            for (n in list) {
                for (a in allFiles(n)) {
                    if (a.blob in written) continue
                    if (!Sync.fetchFull(a)) { missing++; continue }
                    val name = freeName(safeFileName(a.name.substringBeforeLast('.')), "." + a.ext, usedFiles)
                    if (attDir == null) attDir = folder(dir, "attachments")
                    val doc = attDir?.let { DocumentsContract.createDocument(cr, it, a.mime.ifBlank { "application/octet-stream" }, name) } ?: continue
                    cr.openOutputStream(doc, "wt")?.use { out -> Attach.fullFile(ctx, a).inputStream().use { it.copyTo(out) } }
                    // The phone may have changed the name (a clash, or an ending it adds), so the link uses the real one.
                    written[a.blob] = displayName(ctx, doc) ?: name
                    files++
                }
                // Files that are on the note but not placed in its text are listed at the end, so nothing is left behind.
                val inText = blobsIn(n.body)
                val loose = Store.attachmentsOf(n.id).filter { it.blob !in inText }.distinctBy { it.blob }
                val body = (listOf(n.body.trimEnd()) + loose.map { mediaMark(it.name, "att-${it.blob}.${it.ext}", it.isImage) }).filter { it.isNotBlank() }.joinToString("\n\n")
                val text = writeDoc(NoteDoc(n.title.trim(), linkOut(body, written), n.tags.split(','), n.createdAt, n.updatedAt, n.favorite, n.label, n.paper, n.locked, n.quick))
                val name = freeName(safeFileName(titleOf(n)), "", used)
                val doc = DocumentsContract.createDocument(cr, dir, "text/markdown", "$name.md") ?: continue
                cr.openOutputStream(doc, "wt")?.use { it.write(text.toByteArray()) }
                done++
            }
        }
        Result(done, files, missing = missing)
    }

    private fun allFiles(n: Note): List<Attachment> {
        val inText = blobsIn(n.body)
        val own = Store.attachmentsOf(n.id)
        return (own + inText.filter { b -> own.none { it.blob == b } }.mapNotNull { b -> Store.attachments.firstOrNull { it.blob == b } }).distinctBy { it.blob }
    }

    private fun displayName(ctx: Context, u: Uri): String? =
        try { ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } } catch (_: Exception) { null }

    private class Found(val path: String, val uri: Uri, val mime: String)

    private val textEnds = setOf("md", "markdown", "mdown", "txt", "text")
    private fun isText(name: String) = name.substringAfterLast('.', "").lowercase() in textEnds

    /** Notes picked one by one. Files they link to cannot be reached this way, so those links are counted as missing. */
    suspend fun importFiles(ctx: Context, uris: List<Uri>): Result = withContext(Dispatchers.IO) {
        bring(ctx, uris.map { Found(displayName(ctx, it) ?: "Untitled.md", it, "") }, anyName = true)
    }

    /** A whole folder: an export from this app, an Obsidian vault, or any folder of Markdown files. */
    suspend fun importFolder(ctx: Context, tree: Uri): Result = withContext(Dispatchers.IO) {
        val out = ArrayList<Found>()
        fun walk(id: String, path: String, depth: Int) {
            if (depth > 12 || out.size > 20_000) return
            val kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE)
            val dirs = ArrayList<Pair<String, String>>()
            ctx.contentResolver.query(kids, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    if (name.startsWith(".")) continue   // settings folders such as .obsidian and .trash
                    val p = if (path.isEmpty()) name else "$path/$name"
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) dirs.add(c.getString(0) to p)
                    else out.add(Found(p, DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)), c.getString(2) ?: ""))
                }
            }
            dirs.forEach { (i, p) -> walk(i, p, depth + 1) }
        }
        walk(DocumentsContract.getTreeDocumentId(tree), "", 0)
        bring(ctx, out, anyName = false)
    }

    private suspend fun bring(ctx: Context, all: List<Found>, anyName: Boolean): Result {
        val cr = ctx.contentResolver
        fun read(u: Uri, limit: Long): ByteArray? = try { if (Attach.sizeOf(ctx, u) > limit) null else cr.openInputStream(u)?.use { it.readBytes() } } catch (_: Exception) { null }
        val others = all.filter { !isText(it.path) }.associateBy { it.path }
        val have = Store.notes.map { it.title.trim() to it.body.trim() }.toHashSet()
        val folders = Store.notebooks.associate { it.name.lowercase() to it.id }.toMutableMap()
        var notes = 0; var files = 0; var skipped = 0; var missing = 0
        for (f in all) {
            if (!anyName && !isText(f.path)) continue
            val raw = read(f.uri, 5_000_000) ?: continue
            if (raw.take(4000).any { it == 0.toByte() }) continue   // not a text file
            val d = readDoc(String(raw), f.path.substringAfterLast('/').substringBeforeLast('.'))
            val id = UUID.randomUUID().toString()
            val dir = f.path.substringBeforeLast('/', "")
            val atts = ArrayList<Attachment>()
            val body = StringBuilder(d.body)
            for (r in localRefs(d.body).asReversed()) {
                val hit = resolveRef(r.path, dir, others.keys)?.let { others[it] }
                val a = hit?.let { h -> read(h.uri, Attach.MAX)?.let { Attach.put(ctx, it, h.path.substringAfterLast('/'), h.mime, id) } }
                if (a == null) { missing++; continue }
                if (atts.none { it.blob == a.blob }) atts.add(a)
                body.replace(r.range.first, r.range.last + 1, mediaMark(r.name, a.file, a.isImage))
            }
            val text = body.toString()
            if (d.title.trim() to text.trim() in have) { skipped++; continue }
            val folder = dir.split('/').filter { it.isNotEmpty() }.joinToString(" / ").ifEmpty { null }
            val nb = folder?.let { folders.getOrPut(it.lowercase()) { Store.addNotebook(it) } }
            val now = System.currentTimeMillis()
            val made = d.created ?: d.updated ?: now
            Store.bring(
                Note(id, d.title, text, nb, d.label, if (d.paper >= 0) d.paper else Random.nextInt(PaperColors.size), d.favorite, d.quick, null, made, maxOf(d.updated ?: made, made), d.locked && Gate.available(), d.tags.joinToString(", ")),
                atts,
            )
            have.add(d.title.trim() to text.trim())
            notes++; files += atts.size
        }
        Store.finish()
        return Result(notes, files, skipped, missing)
    }

    fun mimeFor(name: String): String = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
}
