package app.notes

// The writing engine behind the editor, kept free of Android so it can be tested on its own.
// Notes stay plain Markdown. Block markers ("# ", "- [ ] ", "- ", "1. ", "> ") are hidden on screen and drawn as
// real checkboxes, bullets, numbers and quote bars; these functions keep those markers whole while editing.

/** Text plus a selection [a, b) (a == b is a caret). */
data class Ed(val text: String, val a: Int, val b: Int = a) {
    val lo get() = minOf(a, b)
    val hi get() = maxOf(a, b)
    val caret get() = a == b
}

enum class Block { Para, H1, H2, H3, Check, Bullet, Number, Quote, Rule, Fence, Code, Table }

/** One line of the note. [end] excludes the line break. [markerEnd] is where the line's own text starts. */
class MdLine(
    val start: Int,
    val end: Int,
    val kind: Block,
    val indent: String = "",
    val markerEnd: Int = start,
    val checked: Boolean = false,
    /** The number in a numbered line, the language after an opening fence, or "head", "sep" or "row" in a table. */
    val label: String = "",
    /** For fence lines: true when this fence opens a block. */
    val opens: Boolean = false,
) {
    val level get() = (indent.map { if (it == '\t') 4 else 1 }.sum() / 2).coerceAtMost(6)
    val isList get() = kind == Block.Check || kind == Block.Bullet || kind == Block.Number
    /** Lines whose marker is replaced by something drawn. */
    val drawnMarker get() = kind == Block.H1 || kind == Block.H2 || kind == Block.H3 || isList || kind == Block.Quote
    val inCode get() = kind == Block.Code || kind == Block.Fence
}

private val reCheck = Regex("""^([ \t]*)[-*+] \[([ xX])\](?: |$)""")
private val reBullet = Regex("""^([ \t]*)[-*+] """)
private val reNumber = Regex("""^([ \t]*)(\d{1,9})[.)] """)
private val reHead = Regex("""^(#{1,6}) """)
private val reQuote = Regex("""^(?:> ?)+""")
private val reFence = Regex("""^[ \t]*(```|~~~)(.*)$""")
private val reRule = Regex("""^[ \t]*(?:(?:-[ \t]*){3,}|(?:\*[ \t]*){3,}|(?:_[ \t]*){3,})$""")

private val reTableSep = Regex("""^[ \t]*\|?[ \t]*:?-+:?[ \t]*(?:\|[ \t]*:?-+:?[ \t]*)*\|?[ \t]*$""")

/** A table is a line with pipes, a line of dashes and pipes under it, and every line with pipes that follows. */
private fun markTables(text: String, lines: MutableList<MdLine>) {
    fun piped(l: MdLine) = l.kind == Block.Para && text.substring(l.start, l.end).contains('|')
    fun set(i: Int, label: String) { lines[i] = MdLine(lines[i].start, lines[i].end, Block.Table, label = label) }
    var i = 1
    while (i < lines.size) {
        if (piped(lines[i]) && piped(lines[i - 1]) && reTableSep.matches(text.substring(lines[i].start, lines[i].end))) {
            set(i - 1, "head"); set(i, "sep")
            i++
            while (i < lines.size && piped(lines[i])) { set(i, "row"); i++ }
        } else i++
    }
}

private var lastText: String? = null
private var lastLines: List<MdLine> = emptyList()

/** The note's lines. One keystroke asks for these many times over, so the latest answer is kept. */
@Synchronized
fun parseMd(text: String): List<MdLine> {
    if (text == lastText) return lastLines
    val out = readLines(text)
    if (text.length > 200) { lastText = text; lastLines = out }
    return out
}

private fun readLines(text: String): List<MdLine> {
    val out = ArrayList<MdLine>()
    var pos = 0
    var fence = false
    for (line in text.split('\n')) {
        val s = pos
        val e = pos + line.length
        val f = reFence.find(line)
        out.add(
            when {
                f != null && (!fence || f.groupValues[2].isBlank()) -> {
                    fence = !fence
                    MdLine(s, e, Block.Fence, markerEnd = e, label = if (fence) f.groupValues[2].trim() else "", opens = fence)
                }
                fence -> MdLine(s, e, Block.Code)
                reRule.matches(line) -> MdLine(s, e, Block.Rule, markerEnd = e)
                else -> lineKind(line, s, e)
            }
        )
        pos = e + 1
    }
    if (text.contains('|')) markTables(text, out)
    return out
}

private fun lineKind(line: String, s: Int, e: Int): MdLine {
    reHead.find(line)?.let {
        val k = when (it.groupValues[1].length) { 1 -> Block.H1; 2 -> Block.H2; else -> Block.H3 }
        return MdLine(s, e, k, markerEnd = s + it.value.length)
    }
    reCheck.find(line)?.let { return MdLine(s, e, Block.Check, it.groupValues[1], s + it.value.length, it.groupValues[2] != " ") }
    reBullet.find(line)?.let { return MdLine(s, e, Block.Bullet, it.groupValues[1], s + it.value.length) }
    reNumber.find(line)?.let { return MdLine(s, e, Block.Number, it.groupValues[1], s + it.value.length, label = it.groupValues[2]) }
    reQuote.find(line)?.let { return MdLine(s, e, Block.Quote, markerEnd = s + it.value.length) }
    return MdLine(s, e, Block.Para)
}

/** The numbers shown for numbered lines: consecutive items at the same depth count up from the first one's number. */
fun listNumbers(lines: List<MdLine>): Map<Int, Int> {
    val out = HashMap<Int, Int>()
    val counters = HashMap<Int, Int>()
    for (l in lines) {
        if (l.kind == Block.Number) {
            val n = counters[l.level]?.plus(1) ?: (l.label.toIntOrNull() ?: 1)
            counters[l.level] = n
            // Deeper levels restart under a new parent.
            counters.keys.filter { it > l.level }.forEach { counters.remove(it) }
            out[l.start] = n
        } else if (l.isList) {
            counters.keys.filter { it >= l.level }.forEach { counters.remove(it) }
        } else if (l.end > l.start || l.kind != Block.Para) {
            counters.clear()
        }
    }
    return out
}

fun lineAt(lines: List<MdLine>, offset: Int): MdLine =
    lines.firstOrNull { offset >= it.start && offset <= it.end } ?: lines.last()

/** Lines touched by the selection. A selection ending exactly at a line start does not take that line. */
fun linesIn(lines: List<MdLine>, e: Ed): List<MdLine> {
    if (e.caret) return listOf(lineAt(lines, e.a))
    return lines.filter { it.start < e.hi && (it.end > e.lo || it.start >= e.lo) }
}

// ---------- edits ----------

/** Replaces [start, end) with [text]. A caret sitting exactly where a [sticky] insertion goes stays in front of it. */
private class Change(val start: Int, val end: Int, val text: String, val sticky: Boolean = false)

/** Applies non-overlapping changes and carries the selection through them. */
private fun apply(e: Ed, changes: List<Change>): Ed {
    val sorted = changes.sortedBy { it.start }
    val sb = StringBuilder()
    var last = 0
    for (c in sorted) { sb.append(e.text, last, c.start); sb.append(c.text); last = c.end }
    sb.append(e.text, last, e.text.length)
    fun map(o: Int): Int {
        var d = 0
        for (c in sorted) {
            if (o > c.end || (o == c.end && !(c.sticky && c.start == c.end))) d += c.text.length - (c.end - c.start)
            else if (o > c.start) return c.start + c.text.length + d
        }
        return o + d
    }
    return Ed(sb.toString(), map(e.a), map(e.b))
}

private fun markerFor(kind: Block, indent: String, n: Int, checked: Boolean = false) = when (kind) {
    Block.H1 -> "# "
    Block.H2 -> "## "
    Block.H3 -> "### "
    Block.Check -> indent + if (checked) "- [x] " else "- [ ] "
    Block.Bullet -> "$indent- "
    Block.Number -> "$indent$n. "
    Block.Quote -> "> "
    else -> ""
}

/** Turns the selected lines into [kind]; if they all are that already, back into plain text. Code is left alone. */
fun setBlock(e: Ed, kind: Block): Ed {
    val lines = parseMd(e.text)
    val picked = linesIn(lines, e).filter { !it.inCode && it.kind != Block.Rule }
    if (picked.isEmpty()) return e
    val target = if (picked.all { it.kind == kind }) Block.Para else kind
    // Numbering continues from a numbered line just above.
    var n = 1
    if (target == Block.Number) {
        val above = lines.lastOrNull { it.end < picked.first().start }
        if (above != null && above.kind == Block.Number && above.indent == picked.first().indent) n = (listNumbers(lines)[above.start] ?: 0) + 1
    }
    val changes = picked.map { l ->
        val keepIndent = if (l.isList) l.indent else ""
        val m = markerFor(target, keepIndent, n, target == Block.Check && l.kind == Block.Check && l.checked)
        if (target == Block.Number) n++
        Change(l.start, l.markerEnd, m)
    }
    return apply(e, changes)
}

fun blockAt(e: Ed): Block = lineAt(parseMd(e.text), e.lo).kind

/** Ticks or unticks the checklist line that starts at [lineStart]. */
fun toggleCheck(e: Ed, lineStart: Int): Ed {
    val l = parseMd(e.text).firstOrNull { it.start == lineStart && it.kind == Block.Check } ?: return e
    val box = e.text.indexOf('[', l.start) + 1
    if (box <= 0 || box >= l.end) return e
    val c = if (l.checked) " " else "x"
    return Ed(e.text.substring(0, box) + c + e.text.substring(box + 1), e.a, e.b)
}

private fun indentOf(l: MdLine) = l.indent

/** Moves list lines one level in or out. */
fun shiftIndent(e: Ed, inward: Boolean): Ed {
    val lines = parseMd(e.text)
    val picked = linesIn(lines, e).filter { it.isList }
    if (picked.isEmpty()) return e
    val changes = picked.mapNotNull { l ->
        if (inward) Change(l.start, l.start, "  ")
        else {
            val ws = indentOf(l)
            when {
                ws.startsWith("\t") -> Change(l.start, l.start + 1, "")
                ws.startsWith("  ") -> Change(l.start, l.start + 2, "")
                ws.startsWith(" ") -> Change(l.start, l.start + 1, "")
                else -> null
            }
        }
    }
    return apply(e, changes)
}

// ---------- inline styles ----------

enum class Inline(val open: String, val close: String, val re: Regex) {
    Bold("**", "**", Regex("""\*\*(?=\S)(.+?)(?<=\S)\*\*""")),
    Italic("*", "*", Regex("""(?<![*\w])\*(?=[^\s*])(.+?)(?<=[^\s*])\*(?![*\w])""")),
    Underline("<u>", "</u>", Regex("""<u>(.+?)</u>""")),
    Strike("~~", "~~", Regex("""~~(?=\S)(.+?)(?<=\S)~~""")),
    Highlight("==", "==", Regex("""==(?=\S)(.+?)(?<=\S)==""")),
    Code("`", "`", Regex("""`([^`\n]+)`""")),
}

private const val DEST = """\((<[^>\n]+>|(?:[^()\s]|\([^()\s]*\))+)(?:[ \t]+"[^"\n]*")?\)"""
private val linkRe = Regex("""(!?)\[([^\]\n]*)]""" + DEST)
private val autoRe = Regex("""(?i)<((?:https?://|mailto:)[^>\s]+)>""")
private val bareRe = Regex("""(?i)(?<![\w/@.])(?:https?://|www\.)(?:[^\s<>()\[\]"`]|\([^\s<>()]*\))+""")
private val schemeRe = Regex("""(?i)^https?://(?:www\.)?(?=\S)""")
private val webRe = Regex("""(?i)^https?://.+""")
private val escRe = Regex("""\\([\\`*_{}\[\]()#+\-.!|<>~=])""")
private val bothRe = Regex("""(?<![*\\])\*\*\*(?=[^\s*])(.+?)(?<=[^\s*])\*\*\*(?!\*)""")
/** Other ways of writing bold and italic, found in imported notes. They are shown, but never typed by the app. */
private val altBoldRe = Regex("""(?<![\w_])__(?=[^\s_])(.+?)(?<=[^\s_])__(?![\w_])""")
private val altItalicRe = Regex("""(?<![\w_])_(?=[^\s_])(.+?)(?<=[^\s_])_(?![\w_])""")

/** Stands in for text that styles must not look inside. Neither a space nor a letter, so marks around it still match. */
private const val FILL = "\uFFFC"

/**
 * Something on a line that is drawn without its marks: a style, a link or an escaped character.
 * [start, textStart) and [textEnd, end) are the marks; what is between them stays on screen.
 */
class Span(val start: Int, val textStart: Int, val textEnd: Int, val end: Int, val style: Inline? = null, val url: String? = null, val image: Boolean = false)

private fun hideEscapesAndCode(line: String): String =
    Inline.Code.re.replace(escRe.replace(line) { FILL + FILL }) { FILL.repeat(it.value.length) }

private fun schemeLen(s: String) = schemeRe.find(s)?.value?.length ?: 0

/** The links in [line]: [text](url), ![alt](url), <url> and plain web addresses. [s] is the line with code blanked. */
private fun linksIn(line: String, s: String): List<Span> {
    val out = ArrayList<Span>()
    fun free(a: Int, z: Int) = out.none { a < it.end && z > it.start }
    for (m in linkRe.findAll(s)) {
        val label = m.groups[2]!!.range
        if (label.isEmpty()) continue
        val d = m.groups[3]!!.range
        val url = escRe.replace(line.substring(d.first, d.last + 1).removeSurrounding("<", ">")) { it.groupValues[1] }
        val shown = line.substring(label.first, label.last + 1)
        out.add(Span(m.range.first, label.first + schemeLen(shown), label.last + 1, m.range.last + 1, url = url, image = m.groupValues[1] == "!"))
    }
    for (m in autoRe.findAll(s)) {
        val a = m.range.first
        val z = m.range.last + 1
        if (free(a, z)) { val u = line.substring(a + 1, z - 1); out.add(Span(a, a + 1 + schemeLen(u), z - 1, z, url = u)) }
    }
    for (m in bareRe.findAll(s)) {
        val a = m.range.first
        var u = m.value.trimEnd('.', ',', ';', ':', '!', '?', '\'', '*', '~', '|')
        if (a >= 2 && s.startsWith("==", a - 2)) u = u.removeSuffix("==")
        if (a >= 1 && s[a - 1] == '_') u = u.trimEnd('_')
        val z = a + u.length
        if (u.replace(Regex("(?i)^(https?://)?(www\\.)?"), "").isEmpty() || u.contains(FILL) || !free(a, z)) continue
        out.add(Span(a, a + schemeLen(u), z, z, url = if (u.startsWith("www.", true)) "https://$u" else u))
    }
    return out.sortedBy { it.start }
}

/** A line's text with escapes, inline code and web addresses blanked out, so styles do not match inside them. */
fun scanText(line: String, forStyle: Inline? = null): String {
    if (forStyle == Inline.Code) return escRe.replace(line) { FILL + FILL }
    val s = hideEscapesAndCode(line)
    val links = linksIn(line, s)
    if (links.isEmpty()) return s
    val c = s.toCharArray()
    for (l in links) {
        val from = if (l.textEnd == l.end) l.start else l.textEnd
        for (i in from until l.end) c[i] = FILL[0]
    }
    return String(c)
}

private val spanCache = object : LinkedHashMap<String, List<Span>>(256, 0.75f, true) {
    override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<Span>>?) = size > 3000
}

/** Everything on the line that is drawn without its marks, as offsets in the whole text. */
fun inlineSpans(text: String, l: MdLine): List<Span> {
    if (l.inCode || l.kind == Block.Rule || l.markerEnd >= l.end || (l.kind == Block.Table && l.label == "sep")) return emptyList()
    val body = text.substring(l.markerEnd, l.end)
    val o = l.markerEnd
    // Lines that did not change are not read again, which keeps typing quick in long notes.
    val found = synchronized(spanCache) { spanCache.getOrPut(body) { readSpans(body) } }
    if (o == 0 || found.isEmpty()) return found
    return found.map { Span(o + it.start, o + it.textStart, o + it.textEnd, o + it.end, it.style, it.url, it.image) }
}

private fun readSpans(body: String): List<Span> {
    val o = 0
    val out = ArrayList<Span>()
    var s = scanText(body)
    fun add(r: IntRange, mark: Int, close: Int, st: Inline) {
        out.add(Span(o + r.first, o + r.first + mark, o + r.last + 1 - close, o + r.last + 1, st))
    }
    // ***Bold and italic*** first, so that bold does not take two of its three stars.
    s = bothRe.replace(s) { m ->
        add(m.range, 3, 3, Inline.Bold); add(m.range, 3, 3, Inline.Italic)
        FILL.repeat(3) + m.groupValues[1] + FILL.repeat(3)
    }
    for (st in Inline.values()) {
        val on = if (st == Inline.Code) scanText(body, st) else s
        for (m in st.re.findAll(on)) add(m.range, st.open.length, st.close.length, st)
    }
    for (m in altBoldRe.findAll(s)) add(m.range, 2, 2, Inline.Bold)
    for (m in altItalicRe.findAll(s)) add(m.range, 1, 1, Inline.Italic)
    val links = linksIn(body, hideEscapesAndCode(body))
    for (k in links) out.add(Span(o + k.start, o + k.textStart, o + k.textEnd, o + k.end, url = k.url, image = k.image))
    // A backslash escape shows only its character. In code and in web addresses a backslash is just a backslash.
    val solid = out.filter { it.style == Inline.Code || it.url != null }
    for (m in escRe.findAll(body)) {
        val a = o + m.range.first
        val inside = solid.any { a >= it.start && a < it.end && !(it.url != null && it.textEnd < it.end && a >= it.textStart && a < it.textEnd) }
        if (!inside) out.add(Span(a, a + 1, a + 2, a + 2))
    }
    return out
}

/** Only these open in another app when tapped. */
fun canOpen(url: String): Boolean = Regex("(?i)^(https?://|mailto:|tel:).+").matches(url)

/** The link shown at [offset], if there is one that can be opened. */
fun linkAt(text: String, lines: List<MdLine>, offset: Int): Span? =
    inlineSpans(text, lineAt(lines, offset)).firstOrNull { it.url != null && canOpen(it.url) && offset >= it.textStart && offset < it.textEnd }

/** Web links that have a line to themselves. These get a preview card above the note, three at most. */
fun cardLinks(text: String): List<String> {
    val out = LinkedHashSet<String>()
    for (l in parseMd(text)) {
        if (l.kind == Block.Table) continue
        val sp = inlineSpans(text, l).firstOrNull { it.url != null } ?: continue
        val alone = (text.substring(l.markerEnd, sp.start) + text.substring(sp.end, l.end)).isBlank()
        if (alone && webRe.matches(sp.url!!)) out.add(sp.url)
        if (out.size == 3) break
    }
    return out.toList()
}

// ---------- pictures, files and link cards in the text ----------

/** Attachments are written as links to the file beside the note in Drive, so other apps can follow them too. */
private val attRe = Regex("^att-([0-9a-f]{16,64})\\.([a-z0-9]{1,10})$")
fun attBlob(url: String): String? = attRe.find(url)?.groupValues?.get(1)

/** A line that holds nothing but one picture, file or web link. It is drawn as a picture or a card. */
class Media(val line: MdLine, val url: String, val name: String, val blob: String?)

fun mediaOn(text: String, l: MdLine): Media? {
    if (l.kind != Block.Para || l.end - l.start < 8) return null
    val sp = inlineSpans(text, l).singleOrNull { it.url != null } ?: return null
    if (text.substring(l.start, sp.start).isNotBlank() || text.substring(sp.end, l.end).isNotBlank()) return null
    val blob = attBlob(sp.url!!)
    if (blob == null && !webRe.matches(sp.url)) return null
    return Media(l, sp.url, text.substring(sp.textStart, sp.textEnd), blob)
}

/** The attachments a note's text shows. */
fun blobsIn(text: String): Set<String> =
    if (!text.contains("(att-")) emptySet()
    else parseMd(text).flatMap { inlineSpans(text, it) }.mapNotNull { s -> s.url?.let(::attBlob) }.toSet()

fun mediaMark(name: String, file: String, image: Boolean): String =
    (if (image) "![" else "[") + name.replace('[', '(').replace(']', ')').replace('\n', ' ').ifBlank { "File" } + "](" + file + ")"

/** Puts [mark] on a line of its own at the caret, with the caret on the line after it. */
fun insertMedia(e: Ed, mark: String): Ed {
    val l = lineAt(parseMd(e.text), e.hi)
    val t = e.text
    val empty = l.kind == Block.Para && t.substring(l.start, l.end).isBlank()
    // Inside code it goes below the block, where it can be drawn.
    val at = if (l.inCode) parseMd(t).let { all -> all.drop(all.indexOf(l)).firstOrNull { it.kind == Block.Fence && !it.opens } ?: all.last() }.end else l.end
    val head = if (empty) t.substring(0, l.start) else t.substring(0, at) + "\n"
    val tail = t.substring(if (empty) l.end else at)
    val out = head + mark + if (tail.startsWith("\n")) tail else "\n" + tail
    return Ed(out, head.length + mark.length + 1)
}

/** Takes the line showing [blob] out of the text. */
fun removeMedia(text: String, blob: String): String {
    val l = parseMd(text).firstOrNull { mediaOn(text, it)?.blob == blob } ?: return text
    return removeMedia(text.substring(0, l.start) + text.substring(minOf(l.end + 1, text.length)), blob)
}

/** The first web address in [text], as written there and as it opens. */
fun firstUrl(text: String): Pair<String, String>? {
    for (l in parseMd(text)) inlineSpans(text, l).firstOrNull { it.url != null && webRe.matches(it.url) }
        ?.let { return text.substring(it.start, it.end) to it.url!! }
    return null
}

/** "https://www.example.com/a/b" -> "example.com". */
fun hostOf(url: String): String =
    url.replace(Regex("(?i)^[a-z]+://"), "").substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@').lowercase().removePrefix("www.")

/** The cells of a table line, as (offset of the cell's last character, how wide it looks without its marks). */
private fun cells(text: String, l: MdLine): List<Pair<Int, Int>> {
    val gone = HashSet<Int>()
    for (s in inlineSpans(text, l)) { gone.addAll(s.start until s.textStart); gone.addAll(s.textEnd until s.end) }
    val scan = hideEscapesAndCode(text.substring(l.start, l.end))
    val out = ArrayList<Pair<Int, Int>>()
    var from = l.start
    for (i in scan.indices) if (scan[i] == '|') {
        val at = l.start + i
        out.add((at - 1) to (from until at).count { it !in gone })
        from = at + 1
    }
    if (from < l.end) out.add((l.end - 1) to (from until l.end).count { it !in gone })
    return out
}

/** Extra room, in characters, to leave after certain offsets so that the columns of every table line up. */
fun tablePads(text: String, lines: List<MdLine>): Map<Int, Int> {
    val out = HashMap<Int, Int>()
    var i = 0
    while (i < lines.size) {
        if (lines[i].kind != Block.Table) { i++; continue }
        val rows = ArrayList<List<Pair<Int, Int>>>()
        do { if (lines[i].label != "sep") rows.add(cells(text, lines[i])); i++ } while (i < lines.size && lines[i].kind == Block.Table && lines[i].label != "head")
        for (c in 0 until (rows.maxOfOrNull { it.size } ?: 0)) {
            val w = rows.maxOf { it.getOrNull(c)?.second ?: 0 }
            for (r in rows) r.getOrNull(c)?.let { (at, len) -> if (len < w && at >= 0 && text[at] != '\n') out[at] = (out[at] ?: 0) + w - len }
        }
    }
    return out
}

/** Which inline styles cover the caret, or every non-blank part of the selection. */
fun activeInline(e: Ed): Set<Inline> {
    val lines = parseMd(e.text)
    val out = HashSet<Inline>()
    for (st in Inline.values()) {
        if (e.caret) {
            val l = lineAt(lines, e.a)
            if (inlineSpans(e.text, l).any { it.style == st && e.a > it.start && e.a < it.end }) out.add(st)
        } else {
            val segs = segments(e, lines)
            if (segs.isNotEmpty() && segs.all { (l, r) -> inlineSpans(e.text, lineAt(lines, r.first)).any { it.style == st && r.first >= it.textStart && r.last < it.textEnd } }) out.add(st)
        }
    }
    return out
}

/** The selected text on each line, trimmed of spaces and skipping hidden markers and code. */
private fun segments(e: Ed, lines: List<MdLine>): List<Pair<MdLine, IntRange>> =
    linesIn(lines, e).filter { !it.inCode && it.kind != Block.Rule }.mapNotNull { l ->
        var s = maxOf(e.lo, l.markerEnd)
        var t = minOf(e.hi, l.end)
        while (s < t && e.text[s].isWhitespace()) s++
        while (t > s && e.text[t - 1].isWhitespace()) t--
        if (s < t) l to (s until t) else null
    }

private fun isWordChar(c: Char) = c.isLetterOrDigit() || c == '_' || c == '\'' || c == '-'

/**
 * Bold, italic and the rest. With a selection: wraps each selected line part, or unwraps when all are wrapped.
 * With a caret: unwraps the span around it, or styles the word under it, or starts an empty styled run.
 */
fun toggleInline(e: Ed, st: Inline): Ed {
    val lines = parseMd(e.text)
    val t = e.text
    if (e.caret) {
        val l = lineAt(lines, e.a)
        if (l.inCode || l.kind == Block.Rule) return e
        inlineSpans(t, l).firstOrNull { it.style == st && e.a >= it.start && e.a <= it.end }?.let { sp ->
            // Taking one style off ***both*** leaves the other's stars.
            val both = t.startsWith("***", sp.start) && sp.textStart - sp.start == 3
            val n = if (both) st.open.length else sp.textStart - sp.start
            val z = if (both) st.close.length else sp.end - sp.textEnd
            return apply(e, listOf(Change(sp.start, sp.start + n, ""), Change(sp.end - z, sp.end, "")))
        }
        var s = e.a
        var z = e.a
        while (s > l.markerEnd && isWordChar(t[s - 1])) s--
        while (z < l.end && isWordChar(t[z])) z++
        if (s < z) return apply(e, listOf(Change(s, s, st.open), Change(z, z, st.close, sticky = true)))
        val out = t.substring(0, e.a) + st.open + st.close + t.substring(e.a)
        return Ed(out, e.a + st.open.length)
    }
    val segs = segments(e, lines)
    if (segs.isEmpty()) return e
    fun wrappedOutside(r: IntRange) = r.first >= st.open.length && t.startsWith(st.open, r.first - st.open.length) &&
        t.startsWith(st.close, r.last + 1) && !(st == Inline.Italic && t.getOrNull(r.first - 2) == '*' && t.getOrNull(r.first - 3) != '*')
    fun wrappedInside(r: IntRange) = r.last - r.first + 1 >= st.open.length + st.close.length + 1 &&
        t.startsWith(st.open, r.first) && t.startsWith(st.close, r.last + 1 - st.close.length)
    val allWrapped = segs.all { (_, r) -> wrappedOutside(r) || wrappedInside(r) }
    val changes = ArrayList<Change>()
    for ((_, r) in segs) {
        if (allWrapped) {
            if (wrappedOutside(r)) {
                changes.add(Change(r.first - st.open.length, r.first, ""))
                changes.add(Change(r.last + 1, r.last + 1 + st.close.length, ""))
            } else {
                changes.add(Change(r.first, r.first + st.open.length, ""))
                changes.add(Change(r.last + 1 - st.close.length, r.last + 1, ""))
            }
        } else {
            changes.add(Change(r.first, r.first, st.open))
            changes.add(Change(r.last + 1, r.last + 1, st.close, sticky = true))
        }
    }
    // The styled text stays selected, without the markers.
    return apply(Ed(t, segs.first().second.first, segs.last().second.last + 1), changes)
}

// ---------- code ----------

/** Fenced block around the selected lines, or the fences removed when the caret is in a block. */
fun toggleCodeBlock(e: Ed): Ed {
    val lines = parseMd(e.text)
    val here = lineAt(lines, e.lo)
    if (here.inCode) {
        val i = lines.indexOf(here)
        val open = (i downTo 0).map { lines[it] }.firstOrNull { it.kind == Block.Fence && it.opens } ?: return e
        val oi = lines.indexOf(open)
        val close = lines.drop(oi + 1).firstOrNull { it.kind == Block.Fence && !it.opens }
        val changes = ArrayList<Change>()
        // Remove each fence line with its line break.
        changes.add(Change(open.start, minOf(open.end + 1, e.text.length), ""))
        if (close != null) {
            val s = if (close.start > 0) close.start - 1 else close.start
            changes.add(Change(maxOf(s, open.end + 1).coerceAtMost(close.start), close.end, ""))
        }
        return apply(e, changes)
    }
    val picked = linesIn(lines, e)
    val first = picked.first()
    val last = picked.last()
    // A block at the very end gets a line after it, so writing can carry on below the card.
    val tail = if (last.end == e.text.length) "\n" else ""
    if (picked.size == 1 && first.start == first.end) {
        val out = e.text.substring(0, first.start) + "```\n\n```" + tail + e.text.substring(first.end)
        return Ed(out, first.start + 4)
    }
    return apply(e, listOf(Change(first.start, first.start, "```\n"), Change(last.end, last.end, "\n```$tail", sticky = true)))
}

/** The main bar's code button: inline code for a word or a one-line selection, a block for empty lines and longer picks. */
fun toggleCode(e: Ed): Ed {
    val lines = parseMd(e.text)
    val here = lineAt(lines, e.lo)
    if (here.inCode) return toggleCodeBlock(e)
    val multi = linesIn(lines, e).size > 1
    val blankLine = e.text.substring(here.markerEnd, here.end).isBlank()
    return if (multi || (e.caret && blankLine && here.kind == Block.Para)) toggleCodeBlock(e) else toggleInline(e, Inline.Code)
}

/** A divider line under the current line, with the caret on a fresh line after it. */
fun insertDivider(e: Ed): Ed {
    val lines = parseMd(e.text)
    val l = lineAt(lines, e.hi)
    val t = e.text
    return if (l.start == l.end) {
        val out = t.substring(0, l.start) + "---\n" + t.substring(l.end)
        Ed(out, l.start + 4)
    } else {
        val out = t.substring(0, l.end) + "\n---\n" + t.substring(l.end)
        Ed(out, l.end + 5)
    }
}

// ---------- typing ----------

/** Keeps the caret out of hidden markers. */
fun snapCaret(e: Ed, from: Int = -1): Ed {
    if (!e.caret) return e
    val l = lineAt(parseMd(e.text), e.a)
    // A picture or file is one thing: the caret stands before it or after it.
    if (e.a > l.start && e.a < l.end && mediaOn(e.text, l)?.blob != null) return Ed(e.text, if (from == l.end) l.start else l.end)
    if (!(l.drawnMarker && e.a < l.markerEnd)) return e
    // Moving left from the start of the text goes on to the end of the line above.
    if (from == l.markerEnd && l.start > 0) return Ed(e.text, l.start - 1)
    return Ed(e.text, l.markerEnd)
}

/**
 * Cleans up what the keyboard did, given the text before ([old]) and after ([new]):
 * backspace into a hidden marker removes the whole marker (or one level of indent), Enter continues lists and
 * quotes or ends them on an empty item, Enter at the start of an item opens an empty item above, Enter in code
 * keeps the indent, and "[] " at the start of a line becomes a checkbox.
 */
fun mdInput(old: Ed, new: Ed): Ed {
    if (new.text == old.text) return snapCaret(new, if (old.caret) old.a else -1)
    val ot = old.text
    // Backspace into a marker.
    if (new.caret && new.text.length == ot.length - 1) {
        val d = new.a
        if (d in 0 until ot.length && ot.removeRange(d, d + 1) == new.text) {
            val l = lineAt(parseMd(ot), d)
            if (d < l.end && mediaOn(ot, l)?.blob != null) return Ed(ot.substring(0, l.start) + ot.substring(l.end), l.start)
            // Joining a line onto a picture would break it, so the caret only steps up to it.
            if (ot[d] == '\n' && d == l.end && mediaOn(ot, l)?.blob != null && d + 1 < ot.length && ot[d + 1] != '\n') return Ed(ot, l.end)
            if (l.drawnMarker && d >= l.start && d < l.markerEnd) {
                if (l.isList && l.indent.isNotEmpty()) return shiftIndent(Ed(ot, l.markerEnd), inward = false)
                val out = ot.substring(0, l.start) + ot.substring(l.markerEnd)
                return Ed(out, l.start)
            }
        }
    }
    // One character typed.
    if (new.caret && new.text.length == ot.length + 1 && new.a >= 1) {
        val p = new.a - 1
        if (ot.substring(0, p) + new.text[p] + ot.substring(p) == new.text) {
            if (new.text[p] == '\n') return enter(old, p) ?: new
            // Text typed on a fence line goes onto its own line, outside the card.
            val f = lineAt(parseMd(ot), p)
            if (mediaOn(ot, f)?.blob != null) return if (p == f.start) Ed(ot.substring(0, p) + new.text[p] + "\n" + ot.substring(p), p + 1)
                else Ed(ot.substring(0, f.end) + "\n" + new.text[p] + ot.substring(f.end), f.end + 2)
            if (f.kind == Block.Fence && !f.opens && p == f.end) {
                val out = ot.substring(0, p) + "\n" + new.text[p] + ot.substring(p)
                return Ed(out, p + 2)
            }
            if (f.kind == Block.Fence && f.opens && p == f.start) {
                val out = ot.substring(0, p) + new.text[p] + "\n" + ot.substring(p)
                return Ed(out, p + 1)
            }
            if (new.text[p] == ' ') {
                val ls = new.text.lastIndexOf('\n', p - 1) + 1
                val head = new.text.substring(ls, p + 1)
                if (head == "[] " || head == "[ ] ") {
                    val out = new.text.substring(0, ls) + "- [ ] " + new.text.substring(p + 1)
                    return Ed(out, ls + 6)
                }
            }
        }
    }
    return new
}

/** Enter typed at [p] in [old]. Null means a plain line break is right. */
private fun enter(old: Ed, p: Int): Ed? {
    val t = old.text
    val lines = parseMd(t)
    val l = lineAt(lines, p)
    val content = t.substring(l.markerEnd.coerceAtMost(l.end), l.end)
    when {
        l.isList || l.kind == Block.Quote -> {
            if (p < l.markerEnd) return null
            val n = (listNumbers(lines)[l.start] ?: 1)
            if (content.isBlank()) {
                // An empty item ends the list (or steps out one level first).
                if (l.isList && l.indent.isNotEmpty()) return shiftIndent(Ed(t, l.markerEnd), inward = false)
                val out = t.substring(0, l.start) + t.substring(l.end)
                return Ed(out, l.start)
            }
            if (p == l.markerEnd) {
                // At the start of the text: an empty item above, the caret stays with the text.
                val m = markerFor(l.kind, l.indent, n)
                val out = t.substring(0, l.start) + m + "\n" + t.substring(l.start)
                return Ed(out, p + m.length + 1)
            }
            val next = markerFor(l.kind, l.indent, n + 1)
            val out = t.substring(0, p) + "\n" + next + t.substring(p)
            return Ed(out, p + 1 + next.length)
        }
        l.kind == Block.H1 || l.kind == Block.H2 || l.kind == Block.H3 -> {
            if (p <= l.markerEnd && content.isNotEmpty()) {
                val out = t.substring(0, l.start) + "\n" + t.substring(l.start)
                return Ed(out, p + 1)
            }
            return null
        }
        l.kind == Block.Code && content.isBlank() && p == l.end -> {
            // Enter on an empty last line leaves the block: the line goes and the caret moves below the card.
            val i = lines.indexOf(l)
            val next = lines.getOrNull(i + 1)
            if (next == null || next.kind != Block.Fence || next.opens) return null
            val cut = t.substring(0, l.start) + t.substring(l.end + 1)
            val fenceEnd = next.end - (l.end + 1 - l.start)
            return if (fenceEnd >= cut.length) Ed(cut + "\n", cut.length + 1) else Ed(cut, fenceEnd + 1)
        }
        l.kind == Block.Code -> {
            val ws = t.substring(l.start, l.end).takeWhile { it == ' ' || it == '\t' }
            if (ws.isEmpty()) return null
            val out = t.substring(0, p) + "\n" + ws + t.substring(p)
            return Ed(out, p + 1 + ws.length)
        }
        else -> return null
    }
}

/** Plain-text preview of a note for cards and search results: no markers, escapes, link targets or "https://www.". */
fun plainPreview(md: String): String {
    val out = ArrayList<String>()
    for (l in parseMd(md)) {
        if (l.kind == Block.Fence || l.kind == Block.Rule || (l.kind == Block.Table && l.label == "sep")) continue
        if (l.kind == Block.Code) { out.add(md.substring(l.start, l.end)); continue }
        val media = mediaOn(md, l)
        if (media?.blob != null) { if (!md.startsWith("!", l.start)) out.add("\uD83D\uDCCE " + media.name); continue }
        val lead = when (l.kind) {
            Block.Check -> l.indent + if (l.checked) "\u2611 " else "\u2610 "
            Block.Bullet -> l.indent + "\u2022 "
            Block.Number -> l.indent + l.label + ". "
            else -> ""
        }
        val keep = BooleanArray(l.end - l.markerEnd) { true }
        for (s in inlineSpans(md, l)) {
            for (i in s.start until s.textStart) keep[i - l.markerEnd] = false
            for (i in s.textEnd until s.end) keep[i - l.markerEnd] = false
        }
        var line = keep.indices.filter { keep[it] }.map { md[l.markerEnd + it] }.joinToString("")
        if (l.kind == Block.Table) line = line.split('|').map { it.trim() }.filter { it.isNotEmpty() }.joinToString("   ")
        out.add(lead + line)
    }
    return out.joinToString("\n")
}

// ---------- link previews ----------

/** What a web page says about itself. */
data class PageInfo(val title: String, val site: String, val image: String)

private val entityRe = Regex("&(#[xX]?[0-9a-fA-F]+|[a-zA-Z]+);")
private fun unescapeHtml(s: String): String = entityRe.replace(s) { m ->
    val e = m.groupValues[1]
    if (e.startsWith("#")) {
        val n = if (e.startsWith("#x", true)) e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull()
        if (n != null && n in 1..0x10FFFF && n !in 0xD800..0xDFFF) String(Character.toChars(n)) else m.value
    } else when (e.lowercase()) { "amp" -> "&"; "quot" -> "\""; "apos" -> "'"; "lt" -> "<"; "gt" -> ">"; "nbsp" -> " "; else -> m.value }
}

private val metaRe = Regex("(?i)<meta\\s[^>]*>")
private val attrRe = Regex("(?i)([a-z:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
private val titleRe = Regex("(?i)<title[^>]*>([^<]*)</title>")
private val wallRe = Regex("(?i)^(log ?in|sign ?in|log into|just a moment|attention required|access denied|forbidden|error|page not found|404|redirecting|before you continue)\\b.*")

/** Reads a page's title, site name and picture. A sign-in or error page gives none, so it never stands in for the link. */
fun parsePage(html: String, url: String): PageInfo {
    val meta = HashMap<String, String>()
    for (m in metaRe.findAll(html)) {
        val at = attrRe.findAll(m.value).associate { it.groupValues[1].lowercase() to (it.groupValues[2] + it.groupValues[3]) }
        val k = (at["property"] ?: at["name"])?.lowercase() ?: continue
        val v = at["content"]?.let { unescapeHtml(it).trim() } ?: continue
        if (v.isNotEmpty() && k !in meta) meta[k] = v
    }
    val title = (meta["og:title"] ?: meta["twitter:title"] ?: unescapeHtml(titleRe.find(html)?.groupValues?.get(1) ?: ""))
        .replace(Regex("\\s+"), " ").trim()
    val site = meta["og:site_name"] ?: ""
    val path = url.substringAfter("://").substringAfter('/', "").lowercase()
    val wall = wallRe.matches(title) || path.startsWith("login") || path.startsWith("checkpoint")
    // A page deep in a site that is only called "Facebook" says nothing about itself.
    val same = path.isNotEmpty() && (title.equals(site, true) || title.equals(hostOf(url).substringBefore('.'), true))
    return PageInfo(if (wall || same) "" else title.take(200), site, if (wall) "" else meta["og:image"] ?: meta["twitter:image"] ?: "")
}
