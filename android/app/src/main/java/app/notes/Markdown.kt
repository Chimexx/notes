package app.notes

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Compose side of the writing engine (MdCore.kt): how a note looks while it is edited.

fun TextFieldValue.ed() = Ed(text, selection.start, selection.end)
fun Ed.value() = TextFieldValue(text, TextRange(a, b))

/** What the keyboard typed, cleaned up by [mdInput]. Untouched input keeps its composition, so typing stays smooth. */
fun mdOnValueChange(old: TextFieldValue, input: TextFieldValue): TextFieldValue {
    val fixed = keepTypedWordOnEnter(old, input)
    val r = mdInput(old.ed(), fixed.ed())
    return if (r.text == fixed.text && r.a == fixed.selection.start && r.b == fixed.selection.end) fixed else r.value()
}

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
    if (!new.text.endsWith(old.text.substring(at))) return new
    val comp = old.composition!!
    if (comp.end != at || new.text.length - plain.length > 40) return new
    return TextFieldValue(plain, TextRange(at + 1))
}

/** Sizes of the editor's layout, in sp, all scaled from the body text size. */
class Metrics(val size: Float) {
    val lineHeight = size * 1.76f
    val gutter = size * 1.7f         // room for a checkbox, bullet or number
    val step = size * 1.45f          // one level of list nesting
    val quoteInset = size * 1.05f
    val codeInset = size * 0.85f
    val codeSize = size * 0.88f
    fun headingSize(k: Block) = when (k) { Block.H1 -> size * 1.5f; Block.H2 -> size * 1.28f; else -> size * 1.12f }
    fun headingLine(k: Block) = when (k) { Block.H1 -> size * 2.35f; Block.H2 -> size * 2.05f; else -> size * 1.85f }
    fun listIndent(l: MdLine) = l.level * step + gutter
}

private val centered = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
private val hidden = SpanStyle(color = Color.Transparent, fontSize = 0.1.sp, letterSpacing = 0.sp)

/**
 * Styles the note in place. Every line becomes its own paragraph so lists can hang their text beside the
 * drawn checkbox or bullet; to keep the text's length (and caret positions) unchanged, the line breaks between
 * paragraphs are swapped for zero-width spaces in what is drawn. Markers are hidden; inline marks show only
 * while the caret is inside them.
 */
class RichText(
    private val ink: Color,
    private val m: Metrics,
    private val sel: TextRange,
    private val lines: List<MdLine>,
    /** Marks show only while someone is writing here. A note that was just opened shows none. */
    private val focused: Boolean = true,
    /** Lines drawn as a picture or card: where they start, and how tall they are in sp. */
    private val tall: Map<Int, Float> = emptyMap(),
) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val s = text.text
        if (lines.isEmpty() || lines.last().end != s.length) return TransformedText(text, OffsetMapping.Identity)
        val chars = s.toCharArray()
        val lastEmpty = lines.size > 1 && lines.last().start == lines.last().end
        for (i in 0 until lines.size - 1) {
            val nl = lines[i].end
            // The break before an empty last line stays, so the caret has a line to sit on.
            if (!(lastEmpty && i == lines.size - 2)) chars[nl] = '\u200B'
        }
        val b = AnnotatedString.Builder(String(chars))
        val dim = ink.copy(alpha = 0.42f)
        val selLo = sel.min
        val selHi = sel.max
        fun near(r0: Int, r1: Int) = focused && selLo <= r1 && selHi >= r0
        val mono = FontFamily.Monospace

        for ((i, l) in lines.withIndex()) {
            val pEnd = if (i < lines.size - 1) l.end + 1 else l.end
            val onLine = near(l.start, l.end)
            val room = tall[l.start]
            if (room != null) {
                // The line keeps its text, unseen, and makes room for what is drawn over it.
                b.addStyle(ParagraphStyle(lineHeight = room.sp, lineHeightStyle = centered), l.start, pEnd)
                b.addStyle(hidden, l.start, l.end)
                continue
            }
            if (pEnd > l.start) {
                val ps = when (l.kind) {
                    Block.Check, Block.Bullet, Block.Number -> ParagraphStyle(textIndent = TextIndent(m.listIndent(l).sp, m.listIndent(l).sp), lineHeight = m.lineHeight.sp, lineHeightStyle = centered)
                    Block.Quote -> ParagraphStyle(textIndent = TextIndent(m.quoteInset.sp, m.quoteInset.sp), lineHeight = m.lineHeight.sp, lineHeightStyle = centered)
                    Block.H1, Block.H2, Block.H3 -> ParagraphStyle(lineHeight = m.headingLine(l.kind).sp, lineHeightStyle = centered)
                    // A closing fence is only the card's bottom edge, so it is kept short.
                    Block.Fence -> ParagraphStyle(textIndent = TextIndent(m.codeInset.sp, m.codeInset.sp), lineHeight = (m.size * if (!l.opens && !onLine) 0.8f else 1.6f).sp, lineHeightStyle = centered)
                    Block.Table -> ParagraphStyle(textIndent = TextIndent(m.codeInset.sp, m.codeInset.sp), lineHeight = (m.size * if (l.label == "sep" && !onLine) 0.7f else 1.6f).sp, lineHeightStyle = centered)
                    Block.Code -> ParagraphStyle(textIndent = TextIndent(m.codeInset.sp, m.codeInset.sp), lineHeight = (m.size * 1.6f).sp, lineHeightStyle = centered)
                    else -> ParagraphStyle(lineHeight = m.lineHeight.sp, lineHeightStyle = centered)
                }
                b.addStyle(ps, l.start, pEnd)
            }
            if (l.end <= l.start && l.kind != Block.Fence) continue
            when (l.kind) {
                Block.Code -> { b.addStyle(SpanStyle(fontFamily = mono, fontSize = m.codeSize.sp), l.start, l.end); continue }
                Block.Fence -> {
                    if (l.end > l.start) {
                        b.addStyle(SpanStyle(fontFamily = mono, fontSize = (m.size * 0.75f).sp, color = dim), l.start, l.end)
                        if (!onLine) {
                            // An opening fence shows only its language name; a closing fence shows nothing.
                            val lead = s.substring(l.start, l.end).indexOfFirst { it != ' ' && it != '\t' }.coerceAtLeast(0)
                            if (l.opens) b.addStyle(hidden, l.start, minOf(l.start + lead + 3, l.end)) else b.addStyle(hidden, l.start, l.end)
                        }
                    }
                    continue
                }
                Block.Rule -> { b.addStyle(if (onLine) SpanStyle(color = dim) else SpanStyle(color = Color.Transparent), l.start, l.end); continue }
                Block.Table -> {
                    // Fixed-width letters, so that padding a cell by whole letters lines the columns up.
                    b.addStyle(SpanStyle(fontFamily = mono, fontSize = m.codeSize.sp, fontWeight = if (l.label == "head") FontWeight.Bold else null), l.start, l.end)
                    if (l.label == "sep") b.addStyle(if (onLine) SpanStyle(color = dim) else SpanStyle(color = Color.Transparent), l.start, l.end)
                    else for (k in l.start until l.end) if (s[k] == '|') b.addStyle(SpanStyle(color = ink.copy(alpha = 0.25f)), k, k + 1)
                }
                Block.H1, Block.H2, Block.H3 -> {
                    b.addStyle(hidden, l.start, l.markerEnd)
                    b.addStyle(SpanStyle(fontSize = m.headingSize(l.kind).sp, fontWeight = if (l.kind == Block.H3) FontWeight.SemiBold else FontWeight.Bold), l.markerEnd, l.end)
                }
                Block.Check -> {
                    b.addStyle(hidden, l.start, l.markerEnd)
                    if (l.checked) b.addStyle(SpanStyle(color = dim, textDecoration = TextDecoration.LineThrough), l.markerEnd, l.end)
                }
                Block.Bullet, Block.Number, Block.Quote -> {
                    b.addStyle(hidden, l.start, l.markerEnd)
                    if (l.kind == Block.Quote) b.addStyle(SpanStyle(color = ink.copy(alpha = 0.78f), fontStyle = FontStyle.Italic), l.markerEnd, l.end)
                }
                else -> {}
            }
            inlineStyles(b, s, l, dim, ::near)
        }
        for ((at, n) in tablePads(s, lines)) b.addStyle(SpanStyle(letterSpacing = (n * m.codeSize * 0.6f).sp), at, at + 1)
        return TransformedText(b.toAnnotatedString(), OffsetMapping.Identity)
    }

    private fun inlineStyles(b: AnnotatedString.Builder, s: String, l: MdLine, dim: Color, near: (Int, Int) -> Boolean) {
        for (sp in inlineSpans(s, l)) {
            val look = when (sp.style) {
                Inline.Bold -> SpanStyle(fontWeight = FontWeight.Bold)
                Inline.Italic -> SpanStyle(fontStyle = FontStyle.Italic)
                Inline.Underline -> SpanStyle(textDecoration = TextDecoration.Underline)
                Inline.Strike -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                Inline.Highlight -> SpanStyle(background = Color(0x66FFC83D))
                Inline.Code -> SpanStyle(fontFamily = FontFamily.Monospace, fontSize = m.codeSize.sp, background = ink.copy(alpha = 0.07f))
                null -> if (sp.url != null) SpanStyle(color = NotesBlue, textDecoration = TextDecoration.Underline) else null
            }
            if (look != null) b.addStyle(look, sp.textStart, sp.textEnd)
            // Marks show while the caret is at them. An address being edited shows in full.
            if (near(sp.start, sp.end)) { if (sp.style != null) { b.addStyle(SpanStyle(color = dim), sp.start, sp.textStart); b.addStyle(SpanStyle(color = dim), sp.textEnd, sp.end) } }
            else {
                if (sp.textStart > sp.start) b.addStyle(hidden, sp.start, sp.textStart)
                if (sp.end > sp.textEnd) b.addStyle(hidden, sp.textEnd, sp.end)
            }
        }
    }
}

/**
 * Everything drawn around the text: code block cards, the faint ruled lines, quote bars, dividers,
 * checkboxes, bullets and list numbers.
 */
fun DrawScope.drawRich(lay: TextLayoutResult, text: String, lines: List<MdLine>, ink: Color, m: Metrics, measurer: TextMeasurer, caret: Int, tall: Set<Int> = emptySet()) {
    if (lay.layoutInput.text.length != text.length || lines.isEmpty() || lines.last().end != text.length) return
    val numbers = listNumbers(lines)
    val codeRows = HashSet<Int>()
    val ruleRows = HashSet<Int>()
    var blockTop = -1f
    var tableTop = 0f
    val radius = 10.dp.toPx()
    val inset = 2.dp.toPx()
    for ((i, l) in lines.withIndex()) {
        val first = lay.getLineForOffset(l.start)
        val last = lay.getLineForOffset(l.end)
        if (l.inCode || l.kind == Block.Table || l.start in tall) for (r in first..last) codeRows.add(r)
        if (l.kind == Block.Table) {
            if (l.label == "head") tableTop = lay.getLineTop(first)
            val next = lines.getOrNull(i + 1)
            if (next == null || next.kind != Block.Table || next.label == "head") {
                drawRoundRect(ink.copy(alpha = 0.065f), Offset(0f, tableTop + inset), Size(size.width, lay.getLineBottom(last) - tableTop - 2 * inset), CornerRadius(radius))
            }
        }
        if (l.kind == Block.Fence && l.opens) blockTop = lay.getLineTop(first)
        val closesBlock = l.inCode && blockTop >= 0f && ((l.kind == Block.Fence && !l.opens) || i == lines.size - 1)
        if (closesBlock) {
            drawRoundRect(ink.copy(alpha = 0.065f), Offset(0f, blockTop + inset), Size(size.width, lay.getLineBottom(last) - blockTop - 2 * inset), CornerRadius(radius))
            blockTop = -1f
        }
    }
    // Faint rules under prose, none in code.
    for (r in 0 until lay.lineCount) {
        if (r in codeRows) continue
        val y = lay.getLineBottom(r) - 1f
        drawLine(ink.copy(alpha = 0.08f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
    }
    val unit = m.size.sp.toPx()
    for (l in lines) {
        val first = lay.getLineForOffset(l.start)
        val top = lay.getLineTop(first)
        val bottom = lay.getLineBottom(first)
        val cy = (top + bottom) / 2f
        val x0 = (l.level * m.step).sp.toPx()
        when (l.kind) {
            Block.Rule -> if (!(caret >= l.start && caret <= l.end)) {
                drawLine(ink.copy(alpha = 0.28f), Offset(0f, cy), Offset(size.width, cy), 1.5.dp.toPx())
            }
            Block.Table -> if (l.label == "sep" && !(caret >= l.start && caret <= l.end)) {
                val side = m.codeInset.sp.toPx()
                drawLine(ink.copy(alpha = 0.25f), Offset(side, cy), Offset(size.width - side, cy), 1.dp.toPx())
            }
            Block.Quote -> {
                val last = lay.getLineForOffset(l.end)
                drawLine(NotesBlue.copy(alpha = 0.6f), Offset(unit * 0.3f, top + 3.dp.toPx()), Offset(unit * 0.3f, lay.getLineBottom(last) - 3.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
            }
            Block.Check -> {
                val box = unit * 1.12f
                val left = x0 + unit * 0.1f
                val tl = Offset(left, cy - box / 2f)
                if (l.checked) {
                    drawRoundRect(NotesBlue, tl, Size(box, box), CornerRadius(box * 0.28f))
                    val p = Path().apply {
                        moveTo(left + box * 0.26f, cy + box * 0.02f)
                        lineTo(left + box * 0.44f, cy + box * 0.19f)
                        lineTo(left + box * 0.75f, cy - box * 0.17f)
                    }
                    drawPath(p, Color.White, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                } else {
                    val w = 1.7.dp.toPx()
                    drawRoundRect(ink.copy(alpha = 0.55f), Offset(tl.x + w / 2, tl.y + w / 2), Size(box - w, box - w), CornerRadius(box * 0.28f), style = Stroke(w))
                }
            }
            Block.Bullet -> {
                val cx = x0 + m.gutter.sp.toPx() * 0.36f
                val r = unit * 0.15f
                when (l.level % 3) {
                    0 -> drawCircle(ink.copy(alpha = 0.8f), r, Offset(cx, cy))
                    1 -> drawCircle(ink.copy(alpha = 0.8f), r * 0.95f, Offset(cx, cy), style = Stroke(1.4.dp.toPx()))
                    else -> drawRect(ink.copy(alpha = 0.8f), Offset(cx - r * 0.85f, cy - r * 0.85f), Size(r * 1.7f, r * 1.7f))
                }
            }
            Block.Number -> {
                val n = numbers[l.start] ?: (l.label.toIntOrNull() ?: 1)
                val label = measurer.measure(AnnotatedString("$n."), TextStyle(color = ink.copy(alpha = 0.72f), fontSize = m.size.sp, fontWeight = FontWeight.Medium))
                val right = x0 + m.gutter.sp.toPx() - unit * 0.4f
                drawText(label, topLeft = Offset(right - label.size.width, cy - label.size.height / 2f))
            }
            else -> {}
        }
    }
}

/** The checklist line whose checkbox is at [pos], as the line's start offset. */
fun checkboxAt(lay: TextLayoutResult, text: String, lines: List<MdLine>, m: Metrics, pos: Offset, density: androidx.compose.ui.unit.Density): Int? {
    if (lay.layoutInput.text.length != text.length || lines.isEmpty() || lines.last().end != text.length) return null
    if (pos.y < 0f || pos.y > lay.size.height) return null
    val row = lay.getLineForVerticalPosition(pos.y)
    val l = lines.firstOrNull { it.kind == Block.Check && lay.getLineForOffset(it.start) == row } ?: return null
    val right = with(density) { (m.listIndent(l)).sp.toPx() + 4.dp.toPx() }
    val left = with(density) { (l.level * m.step).sp.toPx() - 8.dp.toPx() }
    return if (pos.x in left..right) l.start else null
}

/** The link under a finger at [pos], if any. */
fun linkAtPoint(lay: TextLayoutResult, text: String, lines: List<MdLine>, pos: Offset): Span? {
    if (lay.layoutInput.text.length != text.length || lines.isEmpty() || lines.last().end != text.length) return null
    if (pos.y < 0f || pos.y > lay.size.height) return null
    val row = lay.getLineForVerticalPosition(pos.y)
    if (pos.x < lay.getLineLeft(row) || pos.x > lay.getLineRight(row)) return null
    return linkAt(text, lines, lay.getOffsetForPosition(pos))
}
