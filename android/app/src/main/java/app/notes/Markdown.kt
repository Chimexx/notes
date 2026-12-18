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

class MarkdownTransformation(private val ink: Color, private val accent: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val s = text.text
        val b = AnnotatedString.Builder(s)
        val dim = ink.copy(alpha = 0.4f)
        var start = 0
        for (line in s.split("\n")) {
            val end = start + line.length
            val h = headingRe.find(line)
            val t = taskRe.find(line)
            val bl = bulletRe.find(line)
            when {
                h != null -> {
                    val size = when (h.groupValues[1].length) { 1 -> 26.sp; 2 -> 22.sp; else -> 19.sp }
                    b.addStyle(SpanStyle(fontSize = size, fontWeight = FontWeight.Bold), start, end)
                    b.addStyle(SpanStyle(color = dim), start, start + h.value.length)
                }
                t != null -> {
                    b.addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold), start + t.groupValues[1].length, start + t.value.length)
                    if (t.groupValues[2] != " ") {
                        b.addStyle(SpanStyle(color = dim, textDecoration = TextDecoration.LineThrough), start + t.value.length, end)
                    }
                }
                bl != null -> b.addStyle(SpanStyle(color = accent, fontWeight = FontWeight.Bold), start + bl.groupValues[1].length, start + bl.value.length)
                quoteRe.containsMatchIn(line) -> b.addStyle(SpanStyle(fontStyle = FontStyle.Italic, color = ink.copy(alpha = 0.7f)), start, end)
            }
            for (m in boldRe.findAll(line)) {
                b.addStyle(SpanStyle(fontWeight = FontWeight.Bold), start + m.range.first, start + m.range.last + 1)
                b.addStyle(SpanStyle(color = dim), start + m.range.first, start + m.range.first + 2)
                b.addStyle(SpanStyle(color = dim), start + m.range.last - 1, start + m.range.last + 1)
            }
            for (m in italicRe.findAll(line)) {
                b.addStyle(SpanStyle(fontStyle = FontStyle.Italic), start + m.range.first, start + m.range.last + 1)
            }
            for (m in codeRe.findAll(line)) {
                b.addStyle(
                    SpanStyle(fontFamily = FontFamily.Monospace, background = ink.copy(alpha = 0.08f)),
                    start + m.range.first, start + m.range.last + 1,
                )
            }
            start = end + 1
        }
        return TransformedText(b.toAnnotatedString(), OffsetMapping.Identity)
    }
}

/** Plain-text preview of Markdown for note cards. */
fun plainPreview(md: String): String = md.lines().joinToString("\n") { l ->
    l.replace(Regex("^\\s*[-*] \\[ \\] "), "\u2610 ")
        .replace(Regex("^\\s*[-*] \\[[xX]\\] "), "\u2611 ")
        .replace(Regex("^\\s*[-*] "), "\u2022 ")
        .replace(Regex("^#{1,6}\\s+"), "")
        .replace(Regex("^>\\s?"), "")
        .replace("**", "")
        .replace("`", "")
        .replace(Regex("\\*(.+?)\\*"), "$1")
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
