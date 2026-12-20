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

enum class Block { Para, H1, H2, H3, Check, Bullet, Number, Quote, Rule, Fence, Code }

/** One line of the note. [end] excludes the line break. [markerEnd] is where the line's own text starts. */
class MdLine(
    val start: Int,
    val end: Int,
    val kind: Block,
    val indent: String = "",
    val markerEnd: Int = start,
    val checked: Boolean = false,
    /** The number written in a numbered line, or the language after an opening fence. */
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
private val reHead = Regex("""^(#{1,3}) """)
private val reQuote = Regex("""^> ?""")
private val reFence = Regex("""^[ \t]*(```|~~~)(.*)$""")
private val reRule = Regex("""^[ \t]*(?:(?:-[ \t]*){3,}|(?:\*[ \t]*){3,}|(?:_[ \t]*){3,})$""")

fun parseMd(text: String): List<MdLine> {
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

val linkRe = Regex("""(?<!!)\[([^\]\n]+)]\(([^)\s]+)\)""")
private val escRe = Regex("""\\([\\`*_{}\[\]()#+\-.!|<>~=])""")

/** A line's text with escaped characters and inline code blanked out, so other styles do not match inside them. */
fun scanText(line: String, forStyle: Inline? = null): String {
    var s = escRe.replace(line) { "  " }
    if (forStyle != Inline.Code) s = Inline.Code.re.replace(s) { " ".repeat(it.value.length) }
    return s
}

/** Spans of [style] on the line, as offsets in the whole text. */
fun spansOn(text: String, l: MdLine, style: Inline): List<IntRange> {
    if (l.inCode || l.kind == Block.Rule) return emptyList()
    val body = text.substring(l.markerEnd, l.end)
    return style.re.findAll(scanText(body, style)).map { (l.markerEnd + it.range.first)..(l.markerEnd + it.range.last) }.toList()
}

/** Which inline styles cover the caret, or every non-blank part of the selection. */
fun activeInline(e: Ed): Set<Inline> {
    val lines = parseMd(e.text)
    val out = HashSet<Inline>()
    for (st in Inline.values()) {
        if (e.caret) {
            val l = lineAt(lines, e.a)
            if (spansOn(e.text, l, st).any { e.a > it.first && e.a <= it.last }) out.add(st)
        } else {
            val segs = segments(e, lines)
            if (segs.isNotEmpty() && segs.all { (l, r) -> spansOn(e.text, lineAt(lines, r.first), st).any { r.first >= it.first + st.open.length && r.last <= it.last - st.close.length } }) out.add(st)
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
        spansOn(t, l, st).firstOrNull { e.a >= it.first && e.a <= it.last + 1 }?.let { sp ->
            return apply(e, listOf(Change(sp.first, sp.first + st.open.length, ""), Change(sp.last + 1 - st.close.length, sp.last + 1, "")))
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
        t.startsWith(st.close, r.last + 1) && !(st == Inline.Italic && (t.getOrNull(r.first - 2) == '*' || t.getOrNull(r.last + 2) == '*'))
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

/** Plain-text preview of Markdown for note cards and search results: no markers, escapes or links. */
fun plainPreview(md: String): String {
    val out = ArrayList<String>()
    for (l in parseMd(md)) {
        val raw = md.substring(l.start, l.end)
        when (l.kind) {
            Block.Fence, Block.Rule -> continue
            Block.Code -> { out.add(raw); continue }
            else -> {}
        }
        val body = md.substring(l.markerEnd, l.end)
        val lead = when (l.kind) {
            Block.Check -> l.indent + if (l.checked) "\u2611 " else "\u2610 "
            Block.Bullet -> l.indent + "\u2022 "
            Block.Number -> l.indent + l.label + ". "
            else -> ""
        }
        var s = escRe.replace(body) { "\u0001" + it.groupValues[1] }
        s = s.replace(Regex("!\\[([^\\]]*)]\\([^)]*\\)"), "$1")
            .replace(linkRe, "$1")
            .replace("**", "").replace("~~", "").replace("==", "").replace("<u>", "").replace("</u>", "").replace("`", "")
            .replace(Regex("(?<![*\\w])\\*(?![\\s*])(.+?)(?<![\\s*])\\*(?![*\\w])"), "$1")
            .replace("\u0001", "")
        out.add(lead + s)
    }
    return out.joinToString("\n")
}
