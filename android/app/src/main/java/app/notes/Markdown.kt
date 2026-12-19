package app.notes

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp

// Notes are plain Markdown text. The editor only styles the syntax; it never changes the text.
private val boldRe = Regex("""\*\*(.+?)\*\*""")
private val italicRe = Regex("""(?<![*\w])\*(?![\s*])(.+?)(?<![\s*])\*(?![*\w])""")
private val codeRe = Regex("""`([^`\n]+)`""")
private val headingRe = Regex("""^(#{1,3})\s""")
private val taskRe = Regex("""^(\s*)[-*] \[( |x|X)\] """)
private val bulletRe = Regex("""^(\s*)[-*] """)
private val quoteRe = Regex("""^>\s?""")

val ruleRe = Regex("""^\s*-{3,}\s*$""")
val listItemRe = Regex("""^([-*+]|\d+\.)\s""")
private val orderedRe = Regex("""^(\s*)(\d+)\. (.*)$""")
private val taskLineRe = Regex("""^(\s*)([-*]) \[( |x|X)\] (.*)$""")
private val bulletLineRe = Regex("""^(\s*)([-*]) (.*)$""")

/** Marker characters (#, **, *, `) are hidden everywhere except on the line being edited. */
private val hidden = SpanStyle(color = Color.Transparent, fontSize = 1.sp)

private val escRe = Regex("""\\([\\`*_{}\[\]()#+\-.!|<>~])""")
private val linkRe = Regex("""(?<!!)\[([^\]\n]+)]\(([^)\n]+)\)""")
private val strikeRe = Regex("""~~(.+?)~~""")
private val fenceRe = Regex("""^\s*```""")
private val code = SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp)

class MarkdownTransformation(private val ink: Color, private val accent: Color, private val caretLine: Int = -1) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val s = text.text
        val b = AnnotatedString.Builder(s)
        val dim = ink.copy(alpha = 0.4f)
        var start = 0
        var inFence = false
        for ((lineNo, line) in s.split("\n").withIndex()) {
            val end = start + line.length
            val away = lineNo != caretLine
            if (fenceRe.containsMatchIn(line)) {
                inFence = !inFence
                val tick = line.indexOf("```")
                b.addStyle(code.copy(color = dim, background = ink.copy(alpha = 0.07f)), start, end)
                if (away) b.addStyle(hidden, start + tick, start + tick + 3)
                start = end + 1
                continue
            }
            if (inFence) {
                b.addStyle(code.copy(background = ink.copy(alpha = 0.07f)), start, end)
                start = end + 1
                continue
            }
            // Escaped characters (a backslash before punctuation) are plain text, so they are blanked out for matching.
            val scan = escRe.replace(line) { "  " }
            if (away) for (m in escRe.findAll(line)) b.addStyle(hidden, start + m.range.first, start + m.range.first + 1)
            val h = headingRe.find(scan)
            val t = taskRe.find(scan)
            val bl = bulletRe.find(scan)
            when {
                ruleRe.matches(scan) -> if (away) b.addStyle(SpanStyle(color = Color.Transparent), start, end) else b.addStyle(SpanStyle(color = dim), start, end)
                h != null -> {
                    val size = when (h.groupValues[1].length) { 1 -> 26.sp; 2 -> 22.sp; else -> 19.sp }
                    b.addStyle(SpanStyle(fontSize = size, fontWeight = FontWeight.Bold), start, end)
                    b.addStyle(SpanStyle(color = dim), start, start + h.value.length)
                    if (away) b.addStyle(hidden, start, start + h.value.length)
                }
                t != null -> {
                    b.addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold), start + t.groupValues[1].length, start + t.value.length)
                    if (t.groupValues[2] != " ") {
                        b.addStyle(SpanStyle(color = dim, textDecoration = TextDecoration.LineThrough), start + t.value.length, end)
                    }
                }
                bl != null -> b.addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold), start + bl.groupValues[1].length, start + bl.value.length)
                quoteRe.containsMatchIn(scan) -> {
                    b.addStyle(SpanStyle(fontStyle = FontStyle.Italic, color = ink.copy(alpha = 0.7f)), start, end)
                    val q = quoteRe.find(scan)!!
                    if (away) b.addStyle(hidden, start, start + q.value.length)
                }
            }
            for (m in boldRe.findAll(scan)) {
                b.addStyle(SpanStyle(fontWeight = FontWeight.Bold), start + m.range.first, start + m.range.last + 1)
                b.addStyle(SpanStyle(color = dim), start + m.range.first, start + m.range.first + 2)
                b.addStyle(SpanStyle(color = dim), start + m.range.last - 1, start + m.range.last + 1)
                if (away) {
                    b.addStyle(hidden, start + m.range.first, start + m.range.first + 2)
                    b.addStyle(hidden, start + m.range.last - 1, start + m.range.last + 1)
                }
            }
            for (m in italicRe.findAll(scan)) {
                b.addStyle(SpanStyle(fontStyle = FontStyle.Italic), start + m.range.first, start + m.range.last + 1)
                if (away) {
                    b.addStyle(hidden, start + m.range.first, start + m.range.first + 1)
                    b.addStyle(hidden, start + m.range.last, start + m.range.last + 1)
                }
            }
            for (m in strikeRe.findAll(scan)) {
                b.addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), start + m.range.first, start + m.range.last + 1)
                if (away) {
                    b.addStyle(hidden, start + m.range.first, start + m.range.first + 2)
                    b.addStyle(hidden, start + m.range.last - 1, start + m.range.last + 1)
                }
            }
            for (m in linkRe.findAll(scan)) {
                val textEnd = start + m.groups[1]!!.range.last + 1
                b.addStyle(SpanStyle(color = accent, textDecoration = TextDecoration.Underline), start + m.range.first + 1, textEnd)
                if (away) {
                    b.addStyle(hidden, start + m.range.first, start + m.range.first + 1)
                    b.addStyle(hidden, textEnd, start + m.range.last + 1)
                }
            }
            for (m in codeRe.findAll(scan)) {
                b.addStyle(
                    SpanStyle(fontFamily = FontFamily.Monospace, background = ink.copy(alpha = 0.08f)),
                    start + m.range.first, start + m.range.last + 1,
                )
                if (away) {
                    b.addStyle(hidden, start + m.range.first, start + m.range.first + 1)
                    b.addStyle(hidden, start + m.range.last, start + m.range.last + 1)
                }
            }
            start = end + 1
        }
        return TransformedText(b.toAnnotatedString(), OffsetMapping.Identity)
    }
}

fun mdWrap(v: TextFieldValue, marker: String): TextFieldValue {
    val a = v.selection.min
    val z = v.selection.max
    val t = v.text
    val out = t.substring(0, a) + marker + t.substring(a, z) + marker + t.substring(z)
    val sel = if (a == z) TextRange(a + marker.length) else TextRange(a + marker.length, z + marker.length)
    return v.copy(text = out, selection = sel)
}

fun mdPrefixLine(v: TextFieldValue, prefix: String): TextFieldValue {
    val a = v.selection.min
    val ls = v.text.lastIndexOf('\n', a - 1) + 1
    val out = v.text.substring(0, ls) + prefix + v.text.substring(ls)
    return v.copy(text = out, selection = TextRange(v.selection.start + prefix.length, v.selection.end + prefix.length))
}

/** Tapping the "[ ]" of a checklist line ticks or unticks it. Returns null when the tap was somewhere else. */
fun mdToggleTask(v: TextFieldValue, offset: Int): TextFieldValue? {
    val s = v.text
    if (offset < 0 || offset > s.length) return null
    val lineStart = s.lastIndexOf('\n', (offset - 1).coerceAtLeast(0)).let { if (it < 0 || offset == 0) 0 else it + 1 }
    val lineEnd = s.indexOf('\n', lineStart).let { if (it < 0) s.length else it }
    val m = taskRe.find(s.substring(lineStart, lineEnd)) ?: return null
    if (offset > lineStart + m.value.length) return null
    val box = lineStart + m.value.length - 3          // the character inside [ ]
    val next = if (s[box] == ' ') 'x' else ' '
    return v.copy(text = s.substring(0, box) + next + s.substring(box + 1))
}

/** Enter at the end of a list item starts the next one: "1. a" gives "2. ", "- a" gives "- ", "- [ ] a" gives "- [ ] ".
 *  Enter on an empty item ends the list. Anything else is returned unchanged. */
/**
 * Pressing Enter should add a line break and nothing else. Some keyboards also swap the word being typed for
 * their top suggestion when Enter is pressed; when that happens, keep the word as typed.
 */
private fun keepTypedWordOnEnter(old: TextFieldValue, new: TextFieldValue): TextFieldValue {
    if (old.composition == null || !old.selection.collapsed || !new.selection.collapsed) return new
    val at = old.selection.start
    if (at > old.text.length) return new
    val plain = old.text.substring(0, at) + "\n" + old.text.substring(at)
    if (new.text == plain) return new
    val c = new.selection.start
    if (c < 1 || c > new.text.length || new.text[c - 1] != '\n') return new
    // Same text after the caret, and the only other difference is inside the word that was being typed.
    if (!new.text.endsWith(old.text.substring(at))) return new
    val comp = old.composition!!
    if (comp.end != at || new.text.length - plain.length > 40) return new
    return TextFieldValue(plain, TextRange(at + 1))
}

fun mdContinueList(old: TextFieldValue, input: TextFieldValue): TextFieldValue {
    val new = keepTypedWordOnEnter(old, input)
    if (new.text.length != old.text.length + 1 || !new.selection.collapsed) return new
    val c = new.selection.start
    if (c < 1 || new.text[c - 1] != '\n') return new
    if (new.text.removeRange(c - 1, c) != old.text) return new
    val ls = if (c - 2 < 0) 0 else new.text.lastIndexOf('\n', c - 2) + 1
    val prev = new.text.substring(ls, c - 1)
    val next: String
    val rest: String
    val task = taskLineRe.find(prev)
    val bullet = bulletLineRe.find(prev)
    val ordered = orderedRe.find(prev)
    when {
        task != null -> { next = task.groupValues[1] + task.groupValues[2] + " [ ] "; rest = task.groupValues[4] }
        bullet != null -> { next = bullet.groupValues[1] + bullet.groupValues[2] + " "; rest = bullet.groupValues[3] }
        ordered != null -> {
            next = ordered.groupValues[1] + ((ordered.groupValues[2].toIntOrNull() ?: 0) + 1) + ". "
            rest = ordered.groupValues[3]
        }
        else -> return new
    }
    return if (rest.isBlank()) {
        new.copy(text = new.text.substring(0, ls) + new.text.substring(c), selection = TextRange(ls))
    } else {
        new.copy(text = new.text.substring(0, c) + next + new.text.substring(c), selection = TextRange(c + next.length))
    }
}


/** Plain-text preview of Markdown for note cards and search results: no markers, escapes or links. */
fun plainPreview(md: String): String {
    var inFence = false
    val out = ArrayList<String>()
    for (raw in md.lines()) {
        if (fenceRe.containsMatchIn(raw)) { inFence = !inFence; continue }
        if (inFence) { out.add(raw); continue }
        if (ruleRe.matches(raw)) continue
        var l = escRe.replace(raw) { "\u0001" + it.groupValues[1] }
        l = l.replace(Regex("^\\s*[-*+] \\[ \\] "), "\u2610 ")
            .replace(Regex("^\\s*[-*+] \\[[xX]\\] "), "\u2611 ")
            .replace(Regex("^\\s*[-*+] "), "\u2022 ")
            .replace(Regex("^#{1,6}\\s+"), "")
            .replace(Regex("^>\\s?"), "")
            .replace(Regex("!\\[([^\\]]*)]\\([^)]*\\)"), "$1")
            .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
            .replace("**", "").replace("__", "").replace("~~", "").replace("`", "")
            .replace(Regex("(?<![*\\w])\\*(?![\\s*])(.+?)(?<![\\s*])\\*(?![*\\w])"), "$1")
            .replace("\u0001", "")
        out.add(l)
    }
    return out.joinToString("\n")
}

/** Code button: wraps the selection in backticks, or in a fenced block when it spans lines or the line is empty. */
fun mdCode(v: TextFieldValue): TextFieldValue {
    val a = v.selection.min
    val z = v.selection.max
    val t = v.text
    val sel = t.substring(a, z)
    val lineStart = t.lastIndexOf('\n', a - 1) + 1
    val lineEnd = t.indexOf('\n', z).let { if (it < 0) t.length else it }
    val lineEmpty = t.substring(lineStart, lineEnd).isBlank()
    return if (sel.contains('\n') || (a == z && lineEmpty)) {
        val before = if (a > 0 && t[a - 1] != '\n') "\n" else ""
        val open = before + "```\n"
        val out = t.substring(0, a) + open + sel + (if (sel.isEmpty() || sel.endsWith("\n")) "" else "\n") + "```\n" + t.substring(z)
        v.copy(text = out, selection = TextRange(a + open.length, a + open.length + sel.length))
    } else mdWrap(v, "`")
}
