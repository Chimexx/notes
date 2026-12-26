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
import androidx.compose.foundation.layout.heightIn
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
import dev.chrisbanes.haze.haze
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
    // In dark mode the editor writes on dark paper with light ink.
    val dark = ThemeState.isDark
    val appPal = LocalPal.current
    val pg = if (dark) appPal else PaperGlass
    val CardInk = if (dark) DarkInk else app.notes.CardInk
    val EditorMuted = if (dark) Color(0xFF9AA3AE) else app.notes.EditorMuted
    formatInk = CardInk
    val live = Store.get(id) ?: return
    var title by remember(id) { mutableStateOf(live.title) }
    var body by remember(id) { mutableStateOf(TextFieldValue(live.body)) }
    var popup by remember { mutableStateOf("") }          // "", "menu", "colors", "notebook"
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var viewing by remember { mutableStateOf<Attachment?>(null) }
    val titleFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(id) {
        // A brand new note opens with the cursor in the title.
        if (live.title.isEmpty() && live.body.isEmpty()) { kotlinx.coroutines.delay(120); try { titleFocus.requestFocus() } catch (_: Exception) {} }
    }
    val paper = editorPaper(live.paper, dark)
    var panelOpen by remember { mutableStateOf(false) }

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
        ctrl?.isAppearanceLightStatusBars = !ThemeState.isDark
        onDispose { ctrl?.isAppearanceLightStatusBars = !ThemeState.isDark }
    }

    // The text as this screen last read or saved it. It tells the owner's typing apart from a change that synced in.
    val base = remember(id) { arrayOf(live.title, live.body) }
    fun save() {
        val cur = Store.get(id) ?: return
        if (title == base[0] && body.text == base[1]) return
        base[0] = title; base[1] = body.text
        if (cur.title != title || cur.body != body.text) Store.update(cur.copy(title = title, body = body.text))
    }
    // A change from another device shows here at once, unless there is typing here that has not been saved.
    LaunchedEffect(live.title, live.body) {
        if (live.title != base[0] || live.body != base[1]) {
            if (title == base[0] && body.text == base[1]) {
                title = live.title
                val n = live.body.length
                body = TextFieldValue(live.body, androidx.compose.ui.text.TextRange(body.selection.start.coerceAtMost(n), body.selection.end.coerceAtMost(n)))
                base[0] = live.title; base[1] = live.body
            }
        }
    }
    fun edit(f: (Note) -> Note) {
        val cur = Store.get(id) ?: return
        base[0] = title; base[1] = body.text
        Store.update(f(cur.copy(title = title, body = body.text)))
    }
    var toast by remember(id) { mutableStateOf("") }
    var confirmDelete by remember(id) { mutableStateOf(false) }
    var remind by remember(id) { mutableStateOf<Reminder?>(null) }
    val askNotify = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { }
    val exportScope = androidx.compose.runtime.rememberCoroutineScope()
    val exporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { tree ->
        if (tree != null) exportScope.launch {
            Store.get(id)?.let { n -> toast = MdFiles.export(Sync.appCtx, tree, listOf(n)).exported() }
        }
    }
    // Chosen or pasted files go into the text at the cursor.
    fun addFiles(uris: List<android.net.Uri>) {
        scope.launch {
            var lost = 0
            for (u in uris) {
                val a = Attach.add(Sync.appCtx, u, id)
                if (a == null) { lost++; continue }
                change(insertMedia(body.ed(), mediaMark(a.name, a.file, a.isImage)).value(), true)
            }
            save()
            if (lost > 0) toast = if (lost == 1) "That file is over 50 MB or could not be read" else "$lost files are over 50 MB or could not be read"
        }
    }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> addFiles(uris) }

    LaunchedEffect(title, body.text) { delay(600); save() }
    DisposableEffect(id) {
        onDispose {
            if (Store.get(id) != null) {
                if (title.isBlank() && body.text.isBlank() && Store.attachmentsOf(id).isEmpty()) Store.deleteForever(id) else save()
            }
        }
    }
    // Leaving the app saves at once, whatever happens to it next.
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val saveNow by androidx.compose.runtime.rememberUpdatedState { save() }
    DisposableEffect(owner) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) saveNow() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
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
    LaunchedEffect(toast) { if (toast.isNotEmpty()) { delay(2200); toast = "" } }

    val nbName = Store.notebooks.firstOrNull { it.id == live.notebookId }?.name ?: "No folder"
    val date = Dates.stamp(live.updatedAt)
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val imeInset = WindowInsets.ime.asPaddingValues().calculateBottomPadding()

    val haze = remember { dev.chrisbanes.haze.HazeState() }
    Box(Modifier.fillMaxSize().background(paper)) {
        Column(Modifier.fillMaxSize().haze(haze).background(paper).statusBarsPadding()) {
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
                IconBtn(G.Clip, CardInk) { pick.launch(arrayOf("*/*")) }
                IconBtn(G.More, CardInk) { popup = "menu" }
            }
            Row(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (live.label > 0) Box(Modifier.size(12.dp).clip(CircleShape).background(LabelColors[live.label - 1]))
                Text("$nbName, $date", fontSize = 13.sp, color = EditorMuted)
                live.tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { t ->
                    Text("#$t", fontSize = 13.sp, color = NotesBlue, fontWeight = FontWeight.SemiBold)
                }
            }
            // With the keyboard up, the writing area ends above the keyboard and the toolbar, so the line
            // being typed scrolls into view instead of hiding behind them.
            val typing = imeInset > bottomInset
            val viewportBottom = if (typing) imeInset + 66.dp + (if (panelOpen) 300.dp else 0.dp) else 0.dp
            Column(Modifier.weight(1f).fillMaxWidth().padding(bottom = viewportBottom).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                AttachmentRow(id, CardInk, remember(body.text) { blobsIn(body.text) }) { viewing = it }
                MarkdownBody(body, { v, force -> change(v, force) }, Modifier.fillMaxWidth().defaultMinSize(minHeight = 400.dp), "Start writing", lineHeight = 30, ink = CardInk, media = remember(id, live.locked) { MediaHost(id, !live.locked) { viewing = it } }, onFiles = ::addFiles)
                Spacer(Modifier.height(if (typing) 24.dp else if (panelOpen) 330.dp else 110.dp))
            }
        }

        // The floating glass toolbar from the design.
        val toolbarBottom = if (imeInset > bottomInset) imeInset + 8.dp else bottomInset + 18.dp
        // A copied picture or file: offer it right above the toolbar, so pasting it does not depend on the
        // keyboard or the long-press menu.
        val clipCtx = androidx.compose.ui.platform.LocalContext.current
        val cm = remember { clipCtx.getSystemService(android.content.ClipboardManager::class.java) }
        var clipFiles by remember { mutableStateOf(false) }
        var clipDismissed by remember { mutableStateOf<CharSequence?>(null) }
        fun clipLabel(): CharSequence = cm?.primaryClipDescription?.let { "${it.label}|${it.timestamp}|${it.getMimeType(0)}" } ?: ""
        fun checkClip() { clipFiles = holdsFiles(cm?.primaryClipDescription) && clipLabel() != clipDismissed }
        DisposableEffect(cm) {
            val l = android.content.ClipboardManager.OnPrimaryClipChangedListener { clipDismissed = null; checkClip() }
            cm?.addPrimaryClipChangedListener(l)
            checkClip()
            onDispose { cm?.removePrimaryClipChangedListener(l) }
        }
        DisposableEffect(owner) {
            val w = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) checkClip() }
            owner.lifecycle.addObserver(w)
            onDispose { owner.lifecycle.removeObserver(w) }
        }
        androidx.compose.animation.AnimatedVisibility(
            clipFiles && !live.locked,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = toolbarBottom + 66.dp),
            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it / 2 },
            exit = androidx.compose.animation.fadeOut(),
        ) {
            val image = cm?.primaryClipDescription?.let { d -> (0 until d.mimeTypeCount).any { d.getMimeType(it).startsWith("image/") } } == true
            Row(
                Modifier.glass(RoundedCornerShape(22.dp), pg).padding(start = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.clip(RoundedCornerShape(18.dp)).clickable {
                        val files = filesOn(cm?.primaryClip)
                        clipDismissed = clipLabel(); clipFiles = false
                        if (files.isEmpty()) toast = "That copy can't be read" else addFiles(files)
                    }.padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Glyph(if (image) G.Image else G.Clip, NotesBlue, 18.dp, false)
                    Text(if (image) "Paste copied picture" else "Paste copied file", color = CardInk, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    Modifier.size(34.dp).clip(CircleShape).clickable { clipDismissed = clipLabel(); clipFiles = false },
                    contentAlignment = Alignment.Center,
                ) { Glyph(G.Close, CardInk.copy(alpha = 0.6f), 14.dp, false) }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(start = 12.dp, end = 12.dp, bottom = toolbarBottom)) {
            FormatBar(
                value = body, ink = CardInk, onChange = { change(it, force = true) },
                canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty(),
                onUndo = { if (undo.isNotEmpty()) { redo.add(body); body = undo.removeAt(undo.size - 1) } },
                onRedo = { if (redo.isNotEmpty()) { undo.add(body); body = redo.removeAt(redo.size - 1) } },
                barStyle = Modifier.fillMaxWidth().frosted(RoundedCornerShape(28.dp), pg, haze, base = paper).padding(horizontal = 4.dp, vertical = 5.dp),
                panelStyle = Modifier.fillMaxWidth().frosted(RoundedCornerShape(24.dp), pg, haze, base = paper, fill = pg.glassMenu),
                onImage = { pick.launch(arrayOf("image/*")) },
                onPanel = { panelOpen = it },
            )
        }

        viewing?.let { a -> AttachmentViewer(a, onClose = { viewing = null }, onRemove = { change(TextFieldValue(removeMedia(body.text, a.blob)), true); save(); Store.removeAttachment(a); viewing = null }) }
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
            Text(toast, color = CardInk, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 14.dp).frosted(RoundedCornerShape(24.dp), pg, haze, base = paper, fill = pg.glassMenu).padding(horizontal = 20.dp, vertical = 14.dp))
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
                    // The page stays put while the menu fades out, so closing "Tags" never flashes the main menu.
                    val last = remember { arrayOf("menu") }
                    if (popup.isNotEmpty()) last[0] = popup
                    val page = last[0]
                    val screenH = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp.dp
                    PopupCard(
                        pg, min = 264.dp, maxHeight = (screenH - statusTop - maxOf(imeInset, bottomInset) - 24.dp).coerceAtLeast(200.dp),
                        padding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 10.dp),
                        header = {
                            val heading = when (page) { "colors" -> "Label and paper"; "notebook" -> "Move to folder"; "tags" -> "Tags"; else -> "This note" }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(heading, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = EditorMuted, modifier = Modifier.weight(1f))
                                IconBtn(G.Close, CardInk) { popup = "" }
                            }
                        },
                    ) {
                        Column(Modifier.fillMaxWidth().padding(end = 8.dp)) {
                            when (page) {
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
                                    // Every paper colour shows at once, four to a row.
                                    (if (dark) DarkPaperColors else PaperColors).withIndex().chunked(4).forEach { line -> Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        line.forEach { (i, c) ->
                                            Box(
                                                Modifier.size(width = 44.dp, height = 28.dp).clip(RoundedCornerShape(8.dp)).background(c)
                                                    .border(if (live.paper == i) 2.5.dp else 1.dp, if (live.paper == i) CardInk else CardInk.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                                                    .clickable { edit { it.copy(paper = i) } }
                                            )
                                        }
                                    } }
                                }
                                "tags" -> {
                                    var tg by remember { mutableStateOf(live.tags) }
                                    BasicTextField(
                                        value = tg, onValueChange = { tg = it.replace("\n", "") }, maxLines = 5,
                                        textStyle = TextStyle(color = CardInk, fontSize = 16.sp), cursorBrush = SolidColor(NotesBlue),
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(RoundedCornerShape(12.dp)).background(CardInk.copy(alpha = 0.08f)).padding(12.dp),
                                        decorationBox = { inner -> if (tg.isEmpty()) Text("Tags, separated by commas", color = CardInk.copy(alpha = 0.4f), fontSize = 16.sp); inner() },
                                    )
                                    PopupItem("Save tags") { edit { it.copy(tags = tg.trim()) }; popup = "" }
                                }
                                "notebook" -> {
                                    PopupItem("No folder") { edit { it.copy(notebookId = null) }; popup = "" }
                                    Store.notebooks.forEach { nb -> PopupItem(nb.name) { edit { it.copy(notebookId = nb.id) }; popup = "" } }
                                }
                                else -> {
                                    PopupItem("Label and paper color") { popup = "colors" }
                                    PopupItem("Move to folder") { popup = "notebook" }
                                    PopupItem("Remind me") {
                                        popup = ""; save()
                                        val first = body.text.lineSequence().map { plainPreview(it).trim() }.firstOrNull { it.isNotEmpty() } ?: ""
                                        remind = Reminder(title = live.title.ifBlank { first.take(60) }, noteId = id)
                                    }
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
                                        IconBtn(G.Export, CardInk) { popup = ""; save(); if (Gate.isLocked(live)) Gate.require("Export this locked note") { exporter.launch(null) } else exporter.launch(null) }
                                        IconBtn(G.Trash, Color(0xFFCF4141)) { popup = ""; confirmDelete = true }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        remind?.let { r ->
            val rp = if (dark) appPal else LightPal
            GlassSheet(rp, onDismiss = { remind = null }, scroll = false) {
                ReminderEditor(
                    rp, r, isNew = true,
                    onSave = { saved ->
                        Reminders.save(saved); remind = null
                        if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(Sync.appCtx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                        toast = "Reminder set for " + whenText(saved.next() ?: saved.anchor, saved.allDay)
                    },
                    onDelete = { remind = null },
                    onCancel = { remind = null },
                )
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
fun TextBtn(label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.size(width = 44.dp, height = 44.dp).pressScale(source)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = formatInk, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
}

@Composable
internal fun PopupItem(text: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxWidth().heightIn(min = 46.dp).pressScale(source, 0.97f)
            .clickable(interactionSource = source, indication = null, onClick = onClick).padding(vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(text, fontSize = 17.sp, color = formatInk) }
}


private val privateRe = Regex("(?i)\\b(password|passcode|passphrase|pin|cvv|seed phrase|recovery code|api key|secret key)\\b\\s*[:=\\-]\\s*\\S{4,}")

/** True when the text has something like "Password: example-pass-123" in it. */
fun looksPrivate(text: String): Boolean = privateRe.containsMatchIn(text)
