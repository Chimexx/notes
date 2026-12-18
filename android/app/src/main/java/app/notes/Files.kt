package app.notes

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns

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

    /** Writes every live note as its own .md file into the folder the person picked. Returns how many were written. */
    fun exportAll(ctx: Context, tree: Uri): Int {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val used = HashSet<String>()
        var count = 0
        for (n in Store.notes.filter { it.trashedAt == null }) {
            var name = safeName(n.title.ifBlank { n.body.lineSequence().firstOrNull { it.isNotBlank() }?.trimStart('#', ' ') ?: "Untitled" })
            var k = 2
            val base = name
            while (!used.add(name.lowercase())) name = "$base $k".also { k++ }
            val doc = DocumentsContract.createDocument(ctx.contentResolver, parent, "text/markdown", "$name.md") ?: continue
            ctx.contentResolver.openOutputStream(doc, "wt")?.use { it.write(markdownOf(n).toByteArray()) }
            count++
        }
        return count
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
