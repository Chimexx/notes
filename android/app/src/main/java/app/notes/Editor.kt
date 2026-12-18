package app.notes

import kotlinx.coroutines.launch
import androidx.compose.ui.focus.focusRequester
import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val EditorMuted = Color(0xFF48525F)

@Composable
fun Editor(id: String, onHistory: (String) -> Unit = {}, onClose: () -> Unit) {
    val pg = PaperGlass
    val live = Store.get(id) ?: return
    var title by remember(id) { mutableStateOf(live.title) }
    var body by remember(id) { mutableStateOf(TextFieldValue(live.body)) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var popup by remember { mutableStateOf("") }          // "", "menu", "colors", "notebook"
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var viewing by remember { mutableStateOf<Attachment?>(null) }
    val titleFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(id) {
        // A brand new note opens with the cursor in the title.
        if (live.title.isEmpty() && live.body.isEmpty()) { kotlinx.coroutines.delay(120); try { titleFocus.requestFocus() } catch (_: Exception) {} }
    }
    val paper = PaperColors[live.paper % PaperColors.size]
    val caretLine = body.text.take(body.selection.start.coerceIn(0, body.text.length)).count { it == '\n' }
    val style = remember(caretLine) { MarkdownTransformation(CardInk, NotesBlue, caretLine) }

    // Undo and redo: snapshots, grouped when typing quickly.
    val undo = remember(id) { ArrayList<TextFieldValue>() }
    val redo = remember(id) { ArrayList<TextFieldValue>() }
    var lastPush by remember(id) { mutableStateOf(0L) }
    fun change(v: TextFieldValue, force: Boolean = false) {
        if (v.text != body.text) {
            val now = System.currentTimeMillis()
            if (force || now - lastPush > 700) { undo.add(body); if (undo.size > 200) undo.removeAt(0); lastPush = now }
            redo.clear()
        }
        body = v
    }

    // The paper is always light, so the status bar icons are dark while this screen is open.
    val view = LocalView.current
    val window = (view.context as? Activity)?.window
    DisposableEffect(window) {
        val ctrl = window?.let { WindowCompat.getInsetsController(it, view) }
        ctrl?.isAppearanceLightStatusBars = true
        onDispose { ctrl?.isAppearanceLightStatusBars = !ThemeState.isDark }
    }

    fun save() {
        val cur = Store.get(id) ?: return
        if (cur.title != title || cur.body != body.text) Store.update(cur.copy(title = title, body = body.text))
    }
    fun edit(f: (Note) -> Note) {
        val cur = Store.get(id) ?: return
        Store.update(f(cur.copy(title = title, body = body.text)))
    }
    var toast by remember(id) { mutableStateOf("") }
    var confirmDelete by remember(id) { mutableStateOf(false) }
    val exportScope = androidx.compose.runtime.rememberCoroutineScope()
    val exporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { tree ->
        if (tree != null) exportScope.launch {
            Store.get(id)?.let { n -> MdFiles.export(Sync.appCtx, tree, listOf(n)); toast = "Exported with its files" }
        }
    }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) scope.launch { save(); Attach.add(Sync.appCtx, uri, id) } }

    LaunchedEffect(title, body.text) { delay(600); save() }
    DisposableEffect(id) {
        onDispose {
            if (Store.get(id) != null) {
                if (title.isBlank() && body.text.isBlank()) Store.deleteForever(id) else save()
            }
        }
    }
    BackHandler(enabled = popup.isNotEmpty()) { popup = "" }

    // Private-note check: if the text looks like a password, offer to lock the note. Checked on the phone only.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val askPrefs = remember { ctx.getSharedPreferences("private_check", android.content.Context.MODE_PRIVATE) }
    var askLock by remember(id) { mutableStateOf(false) }
    LaunchedEffect(body.text) {
        delay(1500)
        if (!live.locked && !askPrefs.getBoolean(id, false) && Gate.available() && looksPrivate(body.text)) askLock = true
    }
    LaunchedEffect(toast) { if (toast.isNotEmpty()) { delay(2600); toast = "" } }

    val nbName = Store.notebooks.firstOrNull { it.id == live.notebookId }?.name ?: "No notebook"
    val date = SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(live.updatedAt))
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val imeInset = WindowInsets.ime.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize().background(paper)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconBtn(G.Back, CardInk, onClick = onClose)
                BasicTextField(
                    value = title, onValueChange = { title = it }, singleLine = true,
                    textStyle = TextStyle(color = CardInk, fontSize = 21.sp, fontWeight = FontWeight.SemiBold),
                    cursorBrush = SolidColor(NotesBlue),
                    modifier = Modifier.weight(1f).focusRequester(titleFocus),
                    decorationBox = { inner ->
                        if (title.isEmpty()) Text("Title", color = CardInk.copy(alpha = 0.4f), fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                        inner()
                    },
                )
                IconBtn(G.Clip, CardInk) { pick.launch(arrayOf("image/*", "application/pdf")) }
                IconBtn(G.More, CardInk) { popup = "menu" }
            }
            Row(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (live.label > 0) Box(Modifier.size(12.dp).clip(CircleShape).background(LabelColors[live.label - 1]))
                Text("$nbName, $date", fontSize = 13.sp, color = EditorMuted)
                live.tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { t ->
                    Text("#$t", fontSize = 13.sp, color = NotesBlue, fontWeight = FontWeight.SemiBold)
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                AttachmentRow(id) { viewing = it }
                BasicTextField(
                    value = body, onValueChange = { change(mdContinueList(body, it)) },
                    textStyle = TextStyle(color = CardInk, fontSize = 17.sp, lineHeight = 30.sp),
                    cursorBrush = SolidColor(NotesBlue),
                    visualTransformation = style,
                    onTextLayout = { layout = it },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 400.dp).drawBehind {
                        // A faint rule under every line of text, and a stronger one through a "---" line.
                        val l = layout ?: return@drawBehind
                        val text = body.text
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
                                drawLine(Color(0x4D000000), Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx())
                            } else {
                                val y = l.getLineBottom(i) - 1f
                                drawLine(Color(0x13000000), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                            }
                        }
                    }.pointerInput(Unit) {
                        detectTapGestures { pos ->
                            val l = layout ?: return@detectTapGestures
                            val toggled = mdToggleTask(body, l.getOffsetForPosition(pos))
                            if (toggled != null) change(toggled, force = true)
                        }
                    },
                    decorationBox = { inner ->
                        if (body.text.isEmpty()) Text("Start writing", color = CardInk.copy(alpha = 0.4f), fontSize = 17.sp, lineHeight = 30.sp)
                        inner()
                    },
                )
                Spacer(Modifier.height(110.dp))
            }
        }

        // The floating glass toolbar from the design.
        val toolbarBottom = if (imeInset > bottomInset) imeInset + 8.dp else bottomInset + 18.dp
        Row(
            Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = toolbarBottom)
                .fillMaxWidth().glass(RoundedCornerShape(28.dp), pg)
                .padding(horizontal = 4.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBtn(G.Check, CardInk) { change(mdPrefixLine(body, "- [ ] "), force = true) }
            IconBtn(G.List, CardInk) { change(mdPrefixLine(body, "- "), force = true) }
            TextBtn("H") { change(mdPrefixLine(body, "# "), force = true) }
            TextBtn("B") { change(mdWrap(body, "**"), force = true) }
            IconBtn(G.Code, CardInk) { change(mdCode(body), force = true) }
            IconBtn(G.Image, CardInk) { pick.launch(arrayOf("image/*", "application/pdf")) }
            IconBtn(G.Undo, if (undo.isEmpty()) CardInk.copy(alpha = 0.3f) else CardInk) {
                if (undo.isNotEmpty()) { redo.add(body); body = undo.removeAt(undo.size - 1) }
            }
            IconBtn(G.Redo, if (redo.isEmpty()) CardInk.copy(alpha = 0.3f) else CardInk) {
                if (redo.isNotEmpty()) { undo.add(body); body = redo.removeAt(redo.size - 1) }
            }
        }

        viewing?.let { a -> AttachmentViewer(a, onClose = { viewing = null }, onRemove = { Store.removeAttachment(a); viewing = null }) }
        if (askLock) GlassSheet(pg, onDismiss = { askLock = false; askPrefs.edit().putBoolean(id, true).apply() }) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0x29257DE0)), contentAlignment = Alignment.Center) { Glyph(G.Lock, NotesBlue, 26.dp) }
                Text("This looks like a password", color = CardInk, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                Text("Lock the note so it needs your fingerprint or PIN. Its preview is hidden until you choose.", color = EditorMuted, fontSize = 15.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 16.dp))
                val a = remember { MutableInteractionSource() }
                Box(
                    Modifier.fillMaxWidth().height(52.dp).pressScale(a).clip(RoundedCornerShape(26.dp)).background(NotesBlue)
                        .clickable(interactionSource = a, indication = null) { askLock = false; edit { it.copy(locked = true) }; toast = "Locked. Fingerprint or PIN opens it." },
                    contentAlignment = Alignment.Center,
                ) { Text("Lock this note", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                val b = remember { MutableInteractionSource() }
                Box(
                    Modifier.fillMaxWidth().padding(top = 8.dp).height(52.dp).pressScale(b).clip(RoundedCornerShape(26.dp)).background(CardInk.copy(alpha = 0.08f))
                        .clickable(interactionSource = b, indication = null) { askLock = false; askPrefs.edit().putBoolean(id, true).apply(); toast = "Kept unlocked. Notes won\u2019t ask again." },
                    contentAlignment = Alignment.Center,
                ) { Text("Keep it unlocked", color = CardInk, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
                Text("Checked on this phone. Nothing is sent anywhere.", color = EditorMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = toast.isNotEmpty(), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp),
            enter = fadeIn(tween(200)) + androidx.compose.animation.slideInVertically(tween(240)) { 30 }, exit = fadeOut(tween(160)),
        ) {
            Text(toast, color = CardInk, fontWeight = FontWeight.SemiBold, modifier = Modifier.glass(RoundedCornerShape(24.dp), pg).padding(horizontal = 20.dp, vertical = 14.dp))
        }

        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        OverlayLayer(blur = popup.isNotEmpty()) {
            Box(Modifier.fillMaxSize()) {
                androidx.compose.animation.AnimatedVisibility(popup.isNotEmpty(), enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
                    Box(
                        Modifier.fillMaxSize().background(Color(0x1A000000))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { popup = "" }
                    )
                }
                AnimatedVisibility(
                    visible = popup.isNotEmpty(),
                    modifier = Modifier.align(Alignment.TopEnd).padding(end = 10.dp, top = statusTop + 4.dp),
                    enter = scaleIn(tween(200), initialScale = 0.9f, transformOrigin = TransformOrigin(1f, 0f)) + fadeIn(tween(200)),
                    exit = scaleOut(tween(140), targetScale = 0.9f, transformOrigin = TransformOrigin(1f, 0f)) + fadeOut(tween(140)),
                ) {
                    Column(
                        Modifier.width(264.dp).glass(RoundedCornerShape(26.dp), pg, fill = Color(0xD9FFFFFF))
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                            .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
                    ) {
                        val heading = when (popup) { "colors" -> "Label and paper"; "notebook" -> "Move to notebook"; "tags" -> "Tags"; else -> "This note" }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(heading, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = EditorMuted, modifier = Modifier.weight(1f))
                            IconBtn(G.Close, CardInk) { popup = "" }
                        }
                        Column(Modifier.fillMaxWidth().padding(end = 8.dp)) {
                            when (popup) {
                                "colors" -> {
                                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Box(
                                            Modifier.size(26.dp).clip(CircleShape).border(2.dp, if (live.label == 0) CardInk else CardInk.copy(alpha = 0.25f), CircleShape)
                                                .clickable { edit { it.copy(label = 0) } }
                                        )
                                        LabelColors.forEachIndexed { i, c ->
                                            Box(
                                                Modifier.size(26.dp).clip(CircleShape).background(c)
                                                    .then(if (live.label == i + 1) Modifier.border(3.dp, CardInk, CircleShape) else Modifier)
                                                    .clickable { edit { it.copy(label = i + 1) } }
                                            )
                                        }
                                    }
                                    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        PaperColors.forEachIndexed { i, c ->
                                            Box(
                                                Modifier.size(width = 44.dp, height = 28.dp).clip(RoundedCornerShape(8.dp)).background(c)
                                                    .border(if (live.paper == i) 2.5.dp else 1.dp, if (live.paper == i) CardInk else CardInk.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                                                    .clickable { edit { it.copy(paper = i) } }
                                            )
                                        }
                                    }
                                }
                                "tags" -> {
                                    var tg by remember { mutableStateOf(live.tags) }
                                    BasicTextField(
                                        value = tg, onValueChange = { tg = it }, singleLine = true,
                                        textStyle = TextStyle(color = CardInk, fontSize = 16.sp), cursorBrush = SolidColor(NotesBlue),
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x14000000)).padding(12.dp),
                                        decorationBox = { inner -> if (tg.isEmpty()) Text("Tags, separated by commas", color = CardInk.copy(alpha = 0.4f), fontSize = 16.sp); inner() },
                                    )
                                    PopupItem("Save tags") { edit { it.copy(tags = tg.trim()) }; popup = "" }
                                }
                                "notebook" -> {
                                    PopupItem("No notebook") { edit { it.copy(notebookId = null) }; popup = "" }
                                    Store.notebooks.forEach { nb -> PopupItem(nb.name) { edit { it.copy(notebookId = nb.id) }; popup = "" } }
                                }
                                else -> {
                                    PopupItem("Label and paper color") { popup = "colors" }
                                    PopupItem("Move to notebook") { popup = "notebook" }
                                    PopupItem("Version history") { popup = ""; save(); onHistory(id) }
                                    PopupItem(if (live.tags.isBlank()) "Add tags" else "Edit tags") { popup = "tags" }
                                    if (remember(body.text) { body.text.contains(Regex("(?m)^\\s*[-*] \\[[ xX]\\] ")) }) {
                                        PopupItem("Pin checklist to home screen") { popup = ""; save(); ChecklistWidget.pin(Sync.appCtx, id); toast = "Pinned. Add the Notes checklist widget to your home screen." }
                                    }
                                    val canLock = remember { Gate.available() }
                                    Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(1.dp).background(CardInk.copy(alpha = 0.2f)))
                                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                        IconBtn(G.Star, if (live.favorite) Color(0xFFC98B00) else CardInk, filled = live.favorite) { edit { it.copy(favorite = !it.favorite) } }
                                        IconBtn(G.Lock, if (live.locked) NotesBlue else CardInk.copy(alpha = if (canLock || live.locked) 1f else 0.3f)) {
                                            if (live.locked) Gate.require("Remove lock") { edit { it.copy(locked = false) } }
                                            else if (canLock) { edit { it.copy(locked = true) }; toast = "Note locked" }
                                        }
                                        IconBtn(G.Export, CardInk) { popup = ""; save(); exporter.launch(null) }
                                        IconBtn(G.Trash, Color(0xFFCF4141)) { popup = ""; confirmDelete = true }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (confirmDelete) GlassSheet(LightPal, onDismiss = { confirmDelete = false }) {
            SheetTitle("Move this note to Trash?", LightPal)
            Text("You can bring it back from Trash.", color = LightPal.muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill("Cancel", LightPal) { confirmDelete = false }
                Box(
                    Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xFFCF4141))
                        .clickable { confirmDelete = false; save(); Store.trash(id); onClose() }.padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Delete", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
            }
        }
    }
}

@Composable
private fun TextBtn(label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.size(width = 44.dp, height = 44.dp).pressScale(source)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = CardInk, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun PopupItem(text: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxWidth().height(46.dp).pressScale(source, 0.97f)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) { Text(text, fontSize = 17.sp, color = CardInk) }
}


private val privateRe = Regex("(?i)\\b(password|passcode|passphrase|pin|cvv|seed phrase|recovery code|api key|secret key)\\b\\s*[:=\\-]\\s*\\S{4,}")

/** True when the text has something like "Password: example-pass-123" in it. */
fun looksPrivate(text: String): Boolean = privateRe.containsMatchIn(text)
