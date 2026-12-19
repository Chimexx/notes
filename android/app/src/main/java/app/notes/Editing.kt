package app.notes

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The note body used by the full editor and by quick notes: live Markdown styling (raw marks show on the
 * caret line), a faint rule under each line of prose but not under code, a strong rule for "---", lists
 * that continue on Enter, and checkboxes that tick when tapped.
 * [onChange] gets the new value and whether it should start a new undo step.
 */
/** Paper for writing in dark mode: deep, slightly tinted versions of the light papers, easy on the eyes at night. */
val DarkPaperColors = listOf(
    0xFF1D2729, 0xFF292517, 0xFF24212D, 0xFF1D281E,
    0xFF1B2331, 0xFF2B1F1E, 0xFF1C1E22, 0xFF27231C,
).map { Color(it) }

/** Warm off-white for text on dark paper: high contrast without the glare of pure white. */
val DarkInk = Color(0xFFE6E2DA)

fun editorPaper(index: Int, dark: Boolean): Color =
    if (dark) DarkPaperColors[index % DarkPaperColors.size] else PaperColors[index % PaperColors.size]

/** Ink for the formatting buttons; the editor screens set it for light or dark paper. */
var formatInk: Color = CardInk

@Composable
fun MarkdownBody(
    value: TextFieldValue,
    onChange: (TextFieldValue, Boolean) -> Unit,
    modifier: Modifier,
    placeholder: String,
    lineHeight: Int = 30,
    ink: Color = CardInk,
) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val current by rememberUpdatedState(value)
    val emit by rememberUpdatedState(onChange)
    val caretLine = value.text.take(value.selection.start.coerceIn(0, value.text.length)).count { it == '\n' }
    val style = remember(caretLine, ink) { MarkdownTransformation(ink, NotesBlue, caretLine) }
    BasicTextField(
        value = value, onValueChange = { onChange(mdContinueList(value, it), false) },
        textStyle = TextStyle(color = ink, fontSize = 17.sp, lineHeight = lineHeight.sp),
        cursorBrush = SolidColor(NotesBlue),
        visualTransformation = style,
        onTextLayout = { layout = it },
        modifier = modifier.drawBehind {
                        // A faint rule under every line of text, and a stronger one through a "---" line.
                        val l = layout ?: return@drawBehind
                        val text = value.text
                        val ruleLines = HashSet<Int>()
                        var off = 0
                        text.split("\n").forEachIndexed { i, line ->
                            if (i != caretLine && ruleRe.matches(line) && off <= text.length) ruleLines.add(l.getLineForOffset(off.coerceAtMost(text.length)))
                            off += line.length + 1
                        }
                        // Code (fenced blocks and indented lines) is not ruled.
                        val code = ArrayList<IntRange>()
                        var fenced = false; var fenceAt = 0; var pos = 0
                        text.split("\n").forEach { line ->
                            val t = line.trimStart()
                            if (t.startsWith("```") || t.startsWith("~~~")) {
                                if (!fenced) { fenced = true; fenceAt = pos } else { fenced = false; code.add(fenceAt..(pos + line.length)) }
                            } else if (!fenced && line.isNotBlank() && (line.startsWith("    ") || line.startsWith("\t")) &&
                                !listItemRe.containsMatchIn(t)) code.add(pos..(pos + line.length))
                            pos += line.length + 1
                        }
                        if (fenced) code.add(fenceAt..text.length)
                        for (i in 0 until l.lineCount) {
                            if (code.any { l.getLineStart(i) in it }) continue
                            if (i in ruleLines) {
                                val y = (l.getLineTop(i) + l.getLineBottom(i)) / 2f
                                drawLine(ink.copy(alpha = 0.3f), Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx())
                            } else {
                                val y = l.getLineBottom(i) - 1f
                                drawLine(ink.copy(alpha = 0.08f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                            }
                        }
                    }.pointerInput(Unit) {
            detectTapGestures { pos ->
                val l = layout ?: return@detectTapGestures
                val toggled = mdToggleTask(current, l.getOffsetForPosition(pos))
                if (toggled != null) emit(toggled, true)
            }
        },
        decorationBox = { inner ->
            if (value.text.isEmpty()) Text(placeholder, color = ink.copy(alpha = 0.4f), fontSize = 17.sp, lineHeight = lineHeight.sp)
            inner()
        },
    )
}
