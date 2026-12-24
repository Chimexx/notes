package app.notes

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// How notes leave and enter the app, kept free of Android so it can be tested. The shape is the one Obsidian and other
// Markdown apps use: a file per note named after its title, properties on top, and files in an "attachments" folder.

/** A note as a file. */
data class NoteDoc(
    val title: String, val body: String, val tags: List<String> = emptyList(), val created: Long? = null, val updated: Long? = null,
    val favorite: Boolean = false, val label: Int = 0, val paper: Int = -1, val locked: Boolean = false, val quick: Boolean = false,
)

private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
private fun iso(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault()).format(stamp)

fun parseWhen(s0: String): Long? {
    val s = s0.trim().trim('"', '\'')
    if (s.length < 8) return null
    if (s.all { it.isDigit() }) return s.toLongOrNull()?.let { if (s.length <= 10) it * 1000 else it }
    val t = s.replaceFirst(' ', 'T')
    val zone = ZoneId.systemDefault()
    return runCatching { OffsetDateTime.parse(t).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(t).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDate.parse(s.take(10)).atStartOfDay(zone).toInstant().toEpochMilli() }.getOrNull()
}

private fun quoted(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ") + "\""
private fun unquoted(s0: String): String {
    val s = s0.trim()
    if (s.length >= 2 && s.first() == '"' && s.last() == '"') return s.substring(1, s.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
    if (s.length >= 2 && s.first() == '\'' && s.last() == '\'') return s.substring(1, s.length - 1).replace("''", "'")
    return s
}

/** A tag other apps accept: no spaces or commas, no leading #. */
fun tidyTag(t: String) = t.trim().trimStart('#').replace(Regex("\\s+"), "-").replace(",", "")

/** The file's text. Only what is set gets a property, so plain notes stay plain. */
fun writeDoc(d: NoteDoc): String = buildString {
    append("---\n")
    append("title: ").append(quoted(d.title)).append('\n')
    val tags = d.tags.map(::tidyTag).filter { it.isNotEmpty() }
    if (tags.isNotEmpty()) { append("tags:\n"); tags.forEach { append("  - ").append(it).append('\n') } }
    d.created?.let { append("created: ").append(iso(it)).append('\n') }
    d.updated?.let { append("updated: ").append(iso(it)).append('\n') }
    if (d.favorite) append("favorite: true\n")
    if (d.label > 0) append("label: ").append(d.label).append('\n')
    if (d.paper >= 0) append("paper: ").append(d.paper).append('\n')
    if (d.locked) append("locked: true\n")
    if (d.quick) append("quick: true\n")
    append("---\n\n")
    append(d.body)
    if (!d.body.endsWith("\n")) append('\n')
}

/** Reads a Markdown or text file from any app. [fileName] (without its ending) is the title when the file gives none. */
fun readDoc(raw: String, fileName: String): NoteDoc {
    var t = raw.replace("\r\n", "\n").replace('\r', '\n').trimStart('\uFEFF')
    val one = HashMap<String, String>()
    val many = HashMap<String, ArrayList<String>>()
    if (t.startsWith("---\n")) {
        val end = Regex("(?m)^(---|\\.\\.\\.)[ \\t]*$").find(t, 4)
        val head = end?.let { t.substring(4, it.range.first) }
        // A note may also simply begin with a divider; properties always look like "name: value".
        if (head != null && head.lines().all { it.isBlank() || it.startsWith(" ") || it.startsWith("\t") || it.startsWith("-") || it.startsWith("#") || Regex("^[^:]+:(\\s.*)?$").matches(it) }) {
            var key = ""
            for (l in head.lines()) {
                val item = Regex("^\\s*-\\s+(.*)$").find(l)
                val pair = Regex("^([A-Za-z_][\\w -]*):(?:\\s+(.*))?$").find(l)
                if (item != null && key.isNotEmpty()) many.getOrPut(key) { ArrayList() }.add(unquoted(item.groupValues[1]))
                else if (pair != null) { key = pair.groupValues[1].trim().lowercase(); if (pair.groupValues[2].isNotBlank()) one[key] = pair.groupValues[2].trim() }
            }
            t = t.substring(end.range.last + 1).trimStart('\n')
        }
    }
    t = t.replace(Regex("(?i)<br\\s*/?>"), "\n").replace(Regex("\\\\\\n"), "\n")
    var title = one["title"]?.let(::unquoted)?.ifBlank { null }
    val first = t.trimStart('\n').lineSequence().firstOrNull() ?: ""
    if (first.startsWith("# ")) {
        val h = first.removePrefix("# ").trim().trimEnd('#').trim()
        // The heading is the title, unless the file already names itself differently.
        if (title == null || title == h) { title = h; t = t.trimStart('\n').substringAfter('\n', "").trimStart('\n') }
    }
    val inline = (one["tags"] ?: one["tag"])?.let { v -> unquoted(v.trim().removeSurrounding("[", "]")).split(if (v.contains(',') || v.startsWith("[")) Regex(",") else Regex("\\s+")) } ?: emptyList()
    val tags = (inline + (many["tags"] ?: many["tag"] ?: emptyList())).map { tidyTag(unquoted(it)) }.filter { it.isNotEmpty() }.distinct()
    fun time(vararg k: String) = k.firstNotNullOfOrNull { one[it]?.let(::parseWhen) }
    return NoteDoc(
        title = title ?: fileName, body = t.trimEnd('\n'), tags = tags,
        created = time("created", "created_at", "date created", "date", "creation date"), updated = time("updated", "updated_at", "modified", "date modified", "last modified"),
        favorite = one["favorite"] == "true", label = one["label"]?.toIntOrNull()?.takeIf { it in 0..6 } ?: 0, paper = one["paper"]?.toIntOrNull()?.takeIf { it in 0..7 } ?: -1,
        locked = one["locked"] == "true", quick = one["quick"] == "true",
    )
}

/** A name every phone, computer and Drive accepts. Obsidian also cannot link to names with # ^ [ ]. */
fun safeFileName(s: String): String =
    s.replace(Regex("[\\\\/:*?\"<>|#^\\[\\]\\x00-\\x1f]"), " ").replace(Regex("\\s+"), " ").trim().trim('.').trim().let { if (it.length > 80) it.take(80).trim() else it }.ifEmpty { "Untitled" }

/** [name], or "name 2", "name 3" when it is taken. Upper and lower case count as the same, as they do on a Mac. */
fun freeName(name: String, ext: String, used: MutableSet<String>): String {
    var n = name + ext
    var k = 2
    while (!used.add(n.lowercase())) n = "$name ${k++}$ext"
    return n
}

fun encodePath(s: String): String = buildString {
    for (b in s.toByteArray()) {
        val c = b.toInt() and 0xff
        if (c < 128 && (c.toChar().isLetterOrDigit() || c.toChar() in "-_.~/")) append(c.toChar()) else append('%').append("%02X".format(c))
    }
}

fun decodePath(s: String): String {
    val out = java.io.ByteArrayOutputStream()
    var i = 0
    while (i < s.length) {
        val v = if (s[i] == '%' && i + 2 < s.length + 0) s.substring(i + 1, i + 3).toIntOrNull(16) else null
        if (v != null) { out.write(v); i += 3 }
        else { val n = Character.charCount(s.codePointAt(i)); out.write(s.substring(i, i + n).toByteArray()); i += n }
    }
    return String(out.toByteArray())
}

/** Points the note's attachment links at the exported files. [names] is blob to file name inside "attachments". */
fun linkOut(body: String, names: Map<String, String>): String {
    if (!body.contains("(att-")) return body
    return Regex("\\]\\((att-[0-9a-f]{16,64}\\.[a-z0-9]{1,10})\\)").replace(body) { m ->
        names[attBlob(m.groupValues[1])]?.let { "](attachments/" + encodePath(it) + ")" } ?: m.value
    }
}

/** A link in an imported file to another file, as (range in the text, path, shown name, is a picture). */
class LocalRef(val range: IntRange, val path: String, val name: String, val image: Boolean)

private val mdRefRe = Regex("(!?)\\[([^\\]\\n]*)]\\((<[^>\\n]+>|(?:[^()\\s]|\\([^()\\s]*\\))+)(?:[ \\t]+\"[^\"\\n]*\")?\\)")
private val wikiRe = Regex("(!?)\\[\\[([^\\]\\n|#]+)(?:#[^\\]\\n|]*)?(?:\\|([^\\]\\n]*))?]]")

/** Links to files beside the note: [x](a/b.pdf), ![x](b.png) and Obsidian's ![[b.png]]. Web links and other notes are left out. */
fun localRefs(body: String): List<LocalRef> {
    val out = ArrayList<LocalRef>()
    fun usable(p: String) = p.substringAfterLast('/').contains('.') && !Regex("(?i)^([a-z][a-z0-9+.-]*:|#|//).*").matches(p) && !Regex("(?i).*\\.(md|markdown|canvas|base)$").matches(p)
    for (m in mdRefRe.findAll(body)) {
        val p = decodePath(m.groupValues[3].removeSurrounding("<", ">").substringBefore('#'))
        if (usable(p)) out.add(LocalRef(m.range, p, m.groupValues[2].ifBlank { p.substringAfterLast('/') }, m.groupValues[1] == "!"))
    }
    for (m in wikiRe.findAll(body)) {
        val p = m.groupValues[2].trim()
        if (usable(p)) out.add(LocalRef(m.range, p, p.substringAfterLast('/'), m.groupValues[1] == "!"))
    }
    return out.sortedBy { it.range.first }
}

/** Finds the file a link means: from the note's own folder, from the top, or (as Obsidian does) by name anywhere. */
fun resolveRef(path: String, noteFolder: String, files: Collection<String>): String? {
    fun norm(p: String): String {
        val parts = ArrayList<String>()
        for (x in p.split('/')) when (x) { "", "." -> {}; ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1); else -> parts.add(x) }
        return parts.joinToString("/")
    }
    val near = norm("$noteFolder/$path")
    val top = norm(path)
    return files.firstOrNull { it.equals(near, true) } ?: files.firstOrNull { it.equals(top, true) }
        ?: files.filter { it.substringAfterLast('/').equals(top.substringAfterLast('/'), true) }.minByOrNull { it.length }
}

/** What to do with notes whose files are no longer in Drive. */
enum class Gone { Delete, Trash, Reupload }

/**
 * A missing file means "deleted on another device" only for notes already in the Trash. A live note is never simply
 * dropped: one or two go to the Trash here, and when most are missing at once something happened to the folder, so all go up again.
 */
fun planGone(trashed: Boolean, blank: Boolean, missing: Int, synced: Int): Gone = when {
    blank -> Gone.Delete
    missing >= 5 && missing * 2 > synced -> Gone.Reupload
    trashed -> Gone.Delete
    else -> Gone.Trash
}
