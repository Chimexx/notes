package app.notes

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Bulk Markdown import and export, through the system file picker. */
object MdFiles {
    private fun safeName(s: String): String =
        s.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), " ").trim().ifBlank { "Untitled" }.take(80)

    fun markdownOf(n: Note): String {
        val t = n.title.trim()
        val body = n.body
        return if (t.isEmpty() || body.trimStart().startsWith("# ")) body else "# $t\n\n$body"
    }

    private var frontTitle: String? = null

    /** Cleans converted Markdown: line endings, front matter, <br> tags and trailing backslashes. */
    fun tidy(text: String): String {
        var t = text.replace("\r\n", "\n").trimStart('\uFEFF')
        frontTitle = null
        if (t.startsWith("---\n")) {
            val end = t.indexOf("\n---", 3)
            if (end > 0) {
                frontTitle = Regex("(?m)^title:\\s*[\"']?(.+?)[\"']?\\s*$").find(t.substring(0, end))?.groupValues?.get(1)
                t = t.substring(end + 4).trimStart('\n')
            }
        }
        t = t.replace(Regex("<br\\s*/?>"), "\n").replace(Regex("\\\\\\n"), "\n")
        return t
    }

    private fun enc(s: String) = Uri.encode(s)

    /** The note as Markdown, with the pictures and PDFs listed at the end as links to the exported files. */
    fun markdownWithFiles(n: Note, folder: String, files: List<Pair<Attachment, String>>): String {
        var md = markdownOf(n)
        if (files.isNotEmpty()) {
            md = md.trimEnd() + "\n\n## Attachments\n\n" + files.joinToString("\n") { (a, name) ->
                val link = enc(folder) + "/" + enc(name)
                if (a.isPdf) "- [$name]($link)" else "- ![$name]($link)"
            } + "\n"
        }
        return md
    }

    /**
     * Writes the notes as .md files into the folder the person picked. A note with pictures or PDFs gets a
     * "<name> files" folder beside it holding them, and the .md links to each one. Links already in the text stay as they are.
     */
    suspend fun export(ctx: Context, tree: Uri, notes: List<Note>): Int = withContext(Dispatchers.IO) {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val used = HashSet<String>()
        var count = 0
        for (n in notes) {
            var name = safeName(n.title.ifBlank { n.body.lineSequence().firstOrNull { it.isNotBlank() }?.trimStart('#', ' ') ?: "Untitled" })
            var k = 2
            val base = name
            while (!used.add(name.lowercase())) name = "$base $k".also { k++ }
            val written = ArrayList<Pair<Attachment, String>>()
            val atts = Store.attachmentsOf(n.id)
            val folder = "$name files"
            if (atts.isNotEmpty()) {
                val dir = DocumentsContract.createDocument(ctx.contentResolver, parent, DocumentsContract.Document.MIME_TYPE_DIR, folder)
                if (dir != null) {
                    val taken = HashSet<String>()
                    for (a in atts) {
                        if (!Sync.fetchFull(a)) continue
                        var fn = safeName(a.name.substringBeforeLast('.')) + "." + a.ext
                        var m = 2
                        while (!taken.add(fn.lowercase())) fn = safeName(a.name.substringBeforeLast('.')) + " $m." + a.ext.also { m++ }
                        val doc = DocumentsContract.createDocument(ctx.contentResolver, dir, a.mime, fn) ?: continue
                        ctx.contentResolver.openOutputStream(doc, "wt")?.use { out -> Attach.fullFile(ctx, a).inputStream().use { it.copyTo(out) } }
                        written.add(a to fn)
                    }
                }
            }
            val doc = DocumentsContract.createDocument(ctx.contentResolver, parent, "text/markdown", "$name.md") ?: continue
            ctx.contentResolver.openOutputStream(doc, "wt")?.use { it.write(markdownWithFiles(n, folder, written).toByteArray()) }
            count++
        }
        count
    }

    /** Creates one note from each picked file. A leading "# Heading" becomes the title; otherwise the file name does. */
    fun importFiles(ctx: Context, uris: List<Uri>): Int {
        var count = 0
        for (u in uris) {
            val text = try { ctx.contentResolver.openInputStream(u)?.use { String(it.readBytes()) } } catch (_: Exception) { null } ?: continue
            var name = "Untitled"
            ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0).substringBeforeLast('.')
            }
            var body = tidy(text)
            var title = frontTitle ?: name
            val first = body.lineSequence().firstOrNull()
            if (first != null && first.startsWith("# ")) {
                title = first.removePrefix("# ").trim()
                body = body.substringAfter('\n', "").trimStart('\n')
            }
            val n = Store.create(null)
            Store.update(n.copy(title = title, body = body))
            count++
        }
        return count
    }
}
