package app.notes

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

/** The writing size chosen in the text style panel, kept on this phone. */
object EditorPrefs {
    var size by mutableFloatStateOf(17f)
        private set
    private var prefs: SharedPreferences? = null
    fun init(ctx: Context) {
        if (prefs != null) return
        prefs = ctx.getSharedPreferences("editor", Context.MODE_PRIVATE)
        size = prefs!!.getFloat("size", 17f)
    }
    fun step(delta: Float) {
        size = (size + delta).coerceIn(13f, 26f)
        prefs?.edit()?.putFloat("size", size)?.apply()
    }
}

/**
 * The note body used by the full editor and by quick notes. The text is Markdown; on screen the markers turn
 * into headings, checkboxes that tick when tapped, bullets, numbers, quotes, code cards and dividers.
 * [onChange] gets the new value and whether it should start a new undo step.
 */
@Composable
fun MarkdownBody(
    value: TextFieldValue,
    onChange: (TextFieldValue, Boolean) -> Unit,
    modifier: Modifier,
    placeholder: String,
    @Suppress("UNUSED_PARAMETER") lineHeight: Int = 30,
    ink: Color = CardInk,
    media: MediaHost? = null,
    /** Takes pasted pictures and files. Without it only text can be pasted. */
    onFiles: ((List<android.net.Uri>) -> Unit)? = null,
) {
    if (onFiles != null) FilePaste(onFiles) { MarkdownBody(value, onChange, modifier, placeholder, lineHeight, ink, media) }
    else MarkdownField(value, onChange, modifier, placeholder, ink, media)
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun MarkdownField(value: TextFieldValue, onChange: (TextFieldValue, Boolean) -> Unit, modifier: Modifier, placeholder: String, ink: Color, media: MediaHost?) {
    val ctx = LocalContext.current
    remember { EditorPrefs.init(ctx) }
    val m = remember(EditorPrefs.size) { Metrics(EditorPrefs.size) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val current by rememberUpdatedState(value)
    val emit by rememberUpdatedState(onChange)
    val lines = remember(value.text) { parseMd(value.text) }
    val linesNow by rememberUpdatedState(lines)
    val metricsNow by rememberUpdatedState(m)
    var focused by remember { mutableStateOf(false) }
    val focusedNow by rememberUpdatedState(focused)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    var widthPx by remember { mutableStateOf(0) }
    // Pictures, files and links that stand on their own line. A link turns back into text while the cursor is on it.
    val media0 = remember(value.text, media == null) { if (media == null) emptyList() else lines.mapNotNull { mediaOn(value.text, it) } }
    val shown = media0.filter { it.blob != null || !(focused && value.selection.min <= it.line.end && value.selection.max >= it.line.start) }
        .map { Triple(it, it.blob?.let { b -> attachmentFor(media!!.noteId, b) }, value.text.startsWith("!", it.line.start + value.text.substring(it.line.start, it.line.end).indexOfFirst { c -> c != ' ' })) }
    val heights = shown.map { (md, a, image) -> mediaHeight(md, a, image, with(density) { (if (widthPx > 0) widthPx else 900).toDp() }) }
    val tall = remember(shown.map { it.first.line.start }, heights, density) {
        shown.indices.associate { shown[it].first.line.start to with(density) { heights[it].toSp().value } }
    }
    val look = remember(value.text, value.selection, ink, m, focused, tall) { RichText(ink, m, value.selection, lines, focused, tall) }
    // Keeps the line being typed on screen: after each change (and when the keyboard opens), the scrolling
    // parent moves so the cursor, with a line of room under it, is in view.
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val imeBottom = androidx.compose.foundation.layout.WindowInsets.ime.getBottom(density)
    LaunchedEffect(value.text, value.selection, focused, imeBottom) {
        if (!focused) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        val l = layout ?: return@LaunchedEffect
        if (l.layoutInput.text.length != value.text.length) return@LaunchedEffect
        val r = l.getCursorRect(value.selection.end.coerceIn(0, value.text.length))
        val below = with(density) { 56.dp.toPx() }
        val above = with(density) { 16.dp.toPx() }
        bring.bringIntoView(androidx.compose.ui.geometry.Rect(r.left, r.top - above, r.right + 1f, r.bottom + below))
    }
    BasicTextField(
        value = value,
        onValueChange = { onChange(mdOnValueChange(value, it), false) },
        textStyle = TextStyle(color = ink, fontSize = m.size.sp, lineHeight = m.lineHeight.sp),
        cursorBrush = SolidColor(NotesBlue),
        visualTransformation = look,
        onTextLayout = { layout = it },
        modifier = modifier
            .bringIntoViewRequester(bring)
            .onFocusChanged { focused = it.isFocused }
            .onSizeChanged { widthPx = it.width }
            .pointerInput(Unit) {
                // A tap on a checkbox ticks it, before the text field can move the caret or open the keyboard.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val l = layout ?: return@awaitEachGesture
                    val hit = checkboxAt(l, current.text, linesNow, metricsNow, down.position, density)
                    if (hit == null) {
                        // A quick tap opens a link, unless the cursor is already in it to edit it. Holding still selects text.
                        val link = linkAtPoint(l, current.text, linesNow, down.position) ?: return@awaitEachGesture
                        if (focusedNow && current.selection.min <= link.end && current.selection.max >= link.start) return@awaitEachGesture
                        val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            var end: androidx.compose.ui.input.pointer.PointerInputChange? = null
                            while (end == null) {
                                val c = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                                if ((c.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                                if (!c.pressed) end = c
                            }
                            end
                        }
                        if (up != null) { up.consume(); openLink(ctx, link.url!!) }
                        return@awaitEachGesture
                    }
                    down.consume()
                    var tapped = false
                    while (true) {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        c.consume()
                        if (!c.pressed) { tapped = (c.position - down.position).getDistance() < 24.dp.toPx(); break }
                    }
                    if (tapped) emit(toggleCheck(current.ed(), hit).value(), true)
                }
            }
            .drawBehind {
                val l = layout ?: return@drawBehind
                drawRich(l, value.text, lines, ink, m, measurer, if (focused) value.selection.start else -1, tall.keys)
            },
        decorationBox = { inner ->
            if (value.text.isEmpty()) Text(placeholder, color = ink.copy(alpha = 0.4f), fontSize = m.size.sp, lineHeight = m.lineHeight.sp)
            Box {
                inner()
                val lay = layout
                if (media != null && lay != null && lay.layoutInput.text.length == value.text.length) Box(Modifier.matchParentSize()) {
                    val seen = HashMap<String, Int>()
                    shown.forEachIndexed { i, (md, a, image) ->
                        val nth = seen.merge(md.url, 1, Int::plus)!!
                        androidx.compose.runtime.key(md.url, nth) {
                            // Read while placing, so a card always sits where this frame's text left room for it.
                            Box(Modifier.offset {
                                val t = layout ?: lay
                                androidx.compose.ui.unit.IntOffset(0, t.getLineTop(t.getLineForOffset(md.line.start.coerceAtMost(t.layoutInput.text.length))).toInt())
                            }.fillMaxWidth().requiredHeight(heights[i])) { MediaItem(md, a, image, media, ink, widthPx) }
                        }
                    }
                }
            }
        },
    )
}

// ---------- the formatting toolbar ----------

/**
 * The formatting bar under the note, with a text style panel that opens above it.
 * Buttons light up for what is under the caret, and pressing a lit one takes the style off again.
 */
@Composable
fun FormatBar(
    value: TextFieldValue,
    ink: Color,
    onChange: (TextFieldValue) -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    barStyle: Modifier,
    panelStyle: Modifier,
    onImage: (() -> Unit)? = null,
    onPanel: (Boolean) -> Unit = {},
    startOpen: Boolean = false,
) {
    var panel by remember { mutableStateOf(startOpen) }
    val e = value.ed()
    val lines = remember(value.text) { parseMd(value.text) }
    val here = remember(value.text, value.selection) { lineAt(lines, e.lo) }
    val block = here.kind
    val inline = remember(value.text, value.selection) { activeInline(e) }
    fun go(f: (Ed) -> Ed) {
        val r = f(value.ed())
        if (r != value.ed()) onChange(r.value())
    }
    fun showPanel(v: Boolean) { panel = v; onPanel(v) }

    Column(Modifier.fillMaxWidth()) {
        AnimatedVisibility(
            panel,
            enter = fadeIn(tween(180)) + expandVertically(tween(220), expandFrom = Alignment.Bottom),
            exit = fadeOut(tween(140)) + shrinkVertically(tween(180), shrinkTowards = Alignment.Bottom),
        ) {
            Column(panelStyle.padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Paragraph styles.
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StyleChip("Body", ink, block == Block.Para) { go { setBlock(it, Block.Para) } }
                    StyleChip("Title", ink, block == Block.H1, TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold)) { go { setBlock(it, Block.H1) } }
                    StyleChip("Heading", ink, block == Block.H2, TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold)) { go { setBlock(it, Block.H2) } }
                    StyleChip("Subheading", ink, block == Block.H3, TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold)) { go { setBlock(it, Block.H3) } }
                    StyleChip("Quote", ink, block == Block.Quote, TextStyle(fontSize = 15.sp, fontStyle = FontStyle.Italic)) { go { setBlock(it, Block.Quote) } }
                    StyleChip("Code block", ink, here.inCode, TextStyle(fontSize = 14.sp, fontFamily = FontFamily.Monospace)) { go { toggleCodeBlock(it) } }
                }
                // Character styles.
                Row(Modifier.fillMaxWidth()) {
                    Slot { TextTool("B", ink, Inline.Bold in inline, TextStyle(fontWeight = FontWeight.Bold)) { go { toggleInline(it, Inline.Bold) } } }
                    Slot { TextTool("I", ink, Inline.Italic in inline, TextStyle(fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif)) { go { toggleInline(it, Inline.Italic) } } }
                    Slot { TextTool("U", ink, Inline.Underline in inline, TextStyle(textDecoration = TextDecoration.Underline)) { go { toggleInline(it, Inline.Underline) } } }
                    Slot { TextTool("S", ink, Inline.Strike in inline, TextStyle(textDecoration = TextDecoration.LineThrough)) { go { toggleInline(it, Inline.Strike) } } }
                    Slot { Tool(G.Highlight, ink, Inline.Highlight in inline) { go { toggleInline(it, Inline.Highlight) } } }
                    Slot { Tool(G.Code, ink, Inline.Code in inline) { go { toggleInline(it, Inline.Code) } } }
                }
                // Lists and layout.
                Row(Modifier.fillMaxWidth()) {
                    Slot { Tool(G.Check, ink, block == Block.Check) { go { setBlock(it, Block.Check) } } }
                    Slot { Tool(G.List, ink, block == Block.Bullet) { go { setBlock(it, Block.Bullet) } } }
                    Slot { Tool(G.NumList, ink, block == Block.Number) { go { setBlock(it, Block.Number) } } }
                    Slot { Tool(G.Outdent, ink, false, enabled = here.isList && here.indent.isNotEmpty()) { go { shiftIndent(it, inward = false) } } }
                    Slot { Tool(G.Indent, ink, false, enabled = here.isList) { go { shiftIndent(it, inward = true) } } }
                    Slot { Tool(G.Divider, ink, false) { go { insertDivider(it) } } }
                }
                // Writing size, for every note on this phone.
                Row(Modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Text size", color = ink.copy(alpha = 0.7f), fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    TextTool("A", ink, false, TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), enabled = EditorPrefs.size > 13f) { EditorPrefs.step(-1f) }
                    Text("${EditorPrefs.size.toInt()}", color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(34.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    TextTool("A", ink, false, TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold), enabled = EditorPrefs.size < 26f) { EditorPrefs.step(1f) }
                }
            }
        }
        if (panel) Spacer(Modifier.height(8.dp))
        Row(barStyle, verticalAlignment = Alignment.CenterVertically) {
            Slot { Tool(G.Check, ink, block == Block.Check) { go { setBlock(it, Block.Check) } } }
            Slot { Tool(G.List, ink, block == Block.Bullet) { go { setBlock(it, Block.Bullet) } } }
            Slot { Tool(G.NumList, ink, block == Block.Number) { go { setBlock(it, Block.Number) } } }
            Slot { TextTool("Aa", ink, panel, TextStyle(fontWeight = FontWeight.SemiBold)) { showPanel(!panel) } }
            Slot { TextTool("B", ink, Inline.Bold in inline, TextStyle(fontWeight = FontWeight.Bold)) { go { toggleInline(it, Inline.Bold) } } }
            Slot { Tool(G.Code, ink, here.inCode || Inline.Code in inline) { go { toggleCode(it) } } }
            if (onImage != null) Slot { Tool(G.Image, ink, false) { onImage() } }
            Slot { Tool(G.Undo, ink, false, enabled = canUndo) { onUndo() } }
            Slot { Tool(G.Redo, ink, false, enabled = canRedo) { onRedo() } }
        }
    }
}

@Composable
private fun RowScope.Slot(content: @Composable () -> Unit) {
    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { content() }
}

/** A round toolbar button; blue with a soft blue disc when its style is on. */
@Composable
private fun Tool(g: G, ink: Color, active: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    Box(
        Modifier.size(42.dp).pressScale(src).clip(CircleShape)
            .background(if (active) NotesBlue.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Glyph(g, if (!enabled) ink.copy(alpha = 0.3f) else if (active) NotesBlue else ink, 22.dp, pressed) }
}

@Composable
private fun TextTool(label: String, ink: Color, active: Boolean, style: TextStyle, enabled: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Box(
        Modifier.size(42.dp).pressScale(src).clip(CircleShape)
            .background(if (active) NotesBlue.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = TextStyle(fontSize = 18.sp).merge(style), color = if (!enabled) ink.copy(alpha = 0.3f) else if (active) NotesBlue else ink)
    }
}

@Composable
private fun StyleChip(label: String, ink: Color, active: Boolean, style: TextStyle = TextStyle(fontSize = 15.sp), onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Box(
        Modifier.height(40.dp).pressScale(src).clip(RoundedCornerShape(12.dp))
            .background(if (active) NotesBlue.copy(alpha = 0.16f) else ink.copy(alpha = 0.07f))
            .clickable(interactionSource = src, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = style, color = if (active) NotesBlue else ink, maxLines = 1) }
}
