package app.notes

import androidx.compose.foundation.layout.defaultMinSize

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.random.Random

@Composable
internal fun CaptureTheme(content: @Composable () -> Unit) {
    val dark = when (ThemeState.mode) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    ThemeState.isDark = dark
    val pal = if (dark) DarkPal else LightPal
    val scheme = if (dark) darkColorScheme(primary = NotesBlue) else lightColorScheme(primary = NotesBlue)
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalPal provides pal, androidx.compose.material3.LocalContentColor provides pal.text) { content() }
    }
}

private fun ComponentActivity.canLock(): Boolean {
    val allowed = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    return BiometricManager.from(this).canAuthenticate(allowed) == BiometricManager.BIOMETRIC_SUCCESS
}

/** The overlay opened by the home-screen widget. Notes saved here stand alone, in Quick notes. */
class QuickNoteActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.init(this); Sync.init(this); ThemeState.init(this)
        val lockOk = canLock()
        setContent { CaptureTheme { QuickSheet(lockOk) { finish() } } }
        blurBehind()
    }
}

@Composable
private fun QuickSheet(lockOk: Boolean, onDone: () -> Unit) {
    val pal = LocalPal.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var text by remember { mutableStateOf(TextFieldValue("")) }
    val undo = remember { ArrayList<TextFieldValue>() }
    val redo = remember { ArrayList<TextFieldValue>() }
    var lastPush by remember { mutableStateOf(0L) }
    fun change(v: TextFieldValue, force: Boolean = false) {
        if (v.text != text.text) {
            val now = System.currentTimeMillis()
            if (force || now - lastPush > 700) { undo.add(text); if (undo.size > 200) undo.removeAt(0); lastPush = now }
            redo.clear()
        }
        text = v
    }
    var paper by remember { mutableStateOf(Random.nextInt(PaperColors.size)) }
    var locked by remember { mutableStateOf(false) }
    var tags by remember { mutableStateOf("") }
    var tagsOpen by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    val files = remember { mutableStateListOf<Uri>() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) files.add(u) }
    var shown by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { shown = true; delay(250); try { focus.requestFocus() } catch (_: Exception) {} }
    BackHandler(onBack = onDone)

    fun save() {
        if (title.isBlank() && text.text.isBlank() && files.isEmpty()) { onDone(); return }
        scope.launch {
            val n = Store.create(null, quick = true)
            Store.update(n.copy(title = title.trim(), body = text.text, paper = paper, locked = locked, tags = tags.trim()))
            Store.place(n.id, files.mapNotNull { Attach.add(ctx.applicationContext, it, n.id) })
            SyncWorker.later(ctx)
            saved = true
            delay(1400)
            onDone()
        }
    }

    Box(Modifier.fillMaxSize().background(Backdrop.scrim()).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDone() }) {
        AnimatedVisibility(
            visible = shown && !saved, modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(300)) { 80 } + fadeIn(tween(240)), exit = fadeOut(tween(160)),
        ) {
            val dark = ThemeState.isDark
            val ink = if (dark) DarkInk else CardInk
            formatInk = ink
            Column(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 14.dp).statusBarsPadding().navigationBarsPadding().imePadding()
                    .clip(RoundedCornerShape(20.dp)).background(editorPaper(paper, dark)).border(1.dp, if (dark) Color(0x26FFFFFF) else Color(0xD9FFFFFF), RoundedCornerShape(20.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(G.Close, ink, onClick = onDone)
                    Text("Quick note", color = ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    val src = remember { MutableInteractionSource() }
                    Box(
                        Modifier.height(40.dp).pressScale(src).clip(RoundedCornerShape(20.dp)).background(NotesBlue)
                            .clickable(interactionSource = src, indication = null) { save() }.padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("Save", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                }
                Column(Modifier.padding(horizontal = 14.dp)) {
                    BasicTextField(
                        value = title, onValueChange = { title = it }, singleLine = true,
                        textStyle = TextStyle(color = ink, fontSize = 21.sp, fontWeight = FontWeight.SemiBold), cursorBrush = SolidColor(NotesBlue),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        decorationBox = { inner -> if (title.isEmpty()) Text("Title (optional)", color = ink.copy(alpha = 0.4f), fontSize = 21.sp, fontWeight = FontWeight.SemiBold); inner() },
                    )
                    // Same body as the full editor.
                    Column(Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 280.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                        MarkdownBody(text, { v, force -> change(v, force) }, Modifier.fillMaxWidth().defaultMinSize(minHeight = 120.dp).focusRequester(focus), "Start writing", ink = ink)
                    }
                    if (tagsOpen) BasicTextField(
                        value = tags, onValueChange = { tags = it }, singleLine = true,
                        textStyle = TextStyle(color = ink, fontSize = 15.sp), cursorBrush = SolidColor(NotesBlue),
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(ink.copy(alpha = 0.08f)).padding(12.dp),
                        decorationBox = { inner -> if (tags.isEmpty()) Text("Tags, separated by commas", color = ink.copy(alpha = 0.4f), fontSize = 15.sp); inner() },
                    )
                    if (files.isNotEmpty()) Text("${files.size} ${if (files.size == 1) "file" else "files"} will be attached", color = ink.copy(alpha = 0.65f), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                }
                // Formatting, as in the full editor's toolbar.
                Box(Modifier.padding(top = 8.dp)) {
                    FormatBar(
                        value = text, ink = ink, onChange = { change(it, true) },
                        canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty(),
                        onUndo = { if (undo.isNotEmpty()) { redo.add(text); text = undo.removeAt(undo.size - 1) } },
                        onRedo = { if (redo.isNotEmpty()) { undo.add(text); text = redo.removeAt(redo.size - 1) } },
                        barStyle = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(ink.copy(alpha = 0.06f)).padding(horizontal = 2.dp),
                        panelStyle = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(ink.copy(alpha = 0.06f)),
                    )
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(G.Image, ink) { pick.launch(arrayOf("image/*")) }
                    IconBtn(G.Clip, ink) { pick.launch(arrayOf("*/*")) }
                    IconBtn(G.Tag, if (tagsOpen || tags.isNotEmpty()) NotesBlue else ink) { tagsOpen = !tagsOpen }
                    IconBtn(G.Lock, if (locked) NotesBlue else ink.copy(alpha = if (lockOk) 1f else 0.3f)) { if (lockOk) locked = !locked }
                    val src = remember { MutableInteractionSource() }
                    Box(Modifier.size(44.dp).pressScale(src).clickable(interactionSource = src, indication = null) { paper = (paper + 1) % PaperColors.size }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(26.dp).clip(CircleShape).background(editorPaper(paper + 1, dark)).border(2.dp, ink.copy(alpha = 0.5f), CircleShape))
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = saved, modifier = Modifier.align(Alignment.Center), enter = fadeIn(tween(200)), exit = fadeOut(tween(160)),
        ) {
            Text("Saved to Quick notes", color = pal.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                modifier = Modifier.glass(RoundedCornerShape(28.dp), pal, fill = Backdrop.panel(pal)).padding(horizontal = 24.dp, vertical = 16.dp))
        }
    }
}

/** "Save to Notes": what other apps share to Notes. Either a new quick note, or added to a note that already exists. */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.init(this); Sync.init(this); ThemeState.init(this)
        val shared = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: intent.getStringExtra(Intent.EXTRA_TITLE) ?: ""
        @Suppress("DEPRECATION")
        val streams: List<Uri> = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            (if (android.os.Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)) ?: emptyList()
        } else listOfNotNull(if (android.os.Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableExtra(Intent.EXTRA_STREAM))
        setContent { CaptureTheme { ShareSheet(shared, subject, streams) { finish() } } }
        blurBehind()
    }
}

/** What a shared link or text becomes: the typed title (or the best stand-in for it) and a tidy body. */
internal fun composeShare(shared: String, subject: String, typed: String): Pair<String, String> {
    val name = typed.replace(Regex("\\s+"), " ").trim()
    val (found, url) = firstUrl(shared) ?: return name.ifBlank { subject.trim() } to shared.trim()
    val words = shared.replaceFirst(found, "").trim()
    val title = name.ifBlank { subject.trim() }.ifBlank { words.lineSequence().first().take(90) }.ifBlank { "Link from ${hostOf(url)}" }
    // The bare address on its own line: both apps show it short, make it tappable and give it a card.
    return title to listOf(words, url).filter { it.isNotBlank() && it != title }.joinToString("\n\n")
}

@Composable
internal fun ShareSheet(shared: String, subject: String, streams: List<Uri>, startShown: Boolean = false, onDone: () -> Unit) {
    val pal = LocalPal.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val url = remember(shared) { firstUrl(shared)?.second }
    val info = rememberLinkInfo(url)
    val headline = subject.ifBlank { shared.lineSequence().firstOrNull { it.isNotBlank() && !it.startsWith("http") }?.take(90) ?: when { streams.size > 1 -> "${streams.size} files"; streams.size == 1 -> remember(streams) { Attach.nameOf(ctx, streams[0]) }; else -> "Shared item" } }
    var name by remember { mutableStateOf("") }
    var addTo by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(startShown) }
    LaunchedEffect(Unit) { shown = true }
    BackHandler(onBack = onDone)
    val ink = CardInk

    fun save() {
        scope.launch {
            val (title, body) = composeShare(shared, subject.ifBlank { info?.title ?: "" }, name)
            val id: String
            if (addTo && target != null) {
                val n = Store.get(target!!) ?: return@launch
                Store.update(n.copy(body = (n.body.trimEnd() + "\n\n" + listOf(name.trim(), body).filter { it.isNotBlank() }.joinToString("\n")).trim()))
                id = n.id
                saved = "Added to ${n.title.ifBlank { "your note" }}"
            } else {
                val n = Store.create(null, quick = true)
                Store.update(n.copy(title = title, body = body))
                id = n.id
                saved = "Saved to Quick notes"
            }
            if (streams.isNotEmpty()) {
                val done = streams.mapNotNull { Attach.add(ctx.applicationContext, it, id) }
                Store.place(id, done)
                val lost = streams.size - done.size
                if (lost > 0) saved = if (lost == 1) "One file is over 50 MB or could not be read" else "$lost files are over 50 MB or could not be read"
            }
            SyncWorker.later(ctx)
            delay(1400)
            onDone()
        }
    }

    Box(Modifier.fillMaxSize().background(Backdrop.scrim()).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDone() }) {
        AnimatedVisibility(
            visible = shown && saved.isEmpty(), modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(300)) { 80 } + fadeIn(tween(240)), exit = fadeOut(tween(160)),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 14.dp).statusBarsPadding().navigationBarsPadding().imePadding()
                    .glass(RoundedCornerShape(34.dp), pal, fill = Backdrop.panel(pal))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 14.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconBtn(G.Close, pal.text, onClick = onDone)
                    Text("Save to Notes", color = pal.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    val src = remember { MutableInteractionSource() }
                    Box(
                        Modifier.height(40.dp).pressScale(src).clip(RoundedCornerShape(20.dp)).background(NotesBlue)
                            .clickable(interactionSource = src, indication = null) { if (!addTo || target != null) save() }.padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("Save", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                }
                Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                    if (url != null) LinkCard(url, info ?: LinkInfo(subject, "", null), pal.text)
                    else Text(headline, color = pal.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    BasicTextField(
                        value = name, onValueChange = { name = it }, maxLines = 3,
                        textStyle = TextStyle(color = pal.text, fontSize = 16.sp), cursorBrush = SolidColor(NotesBlue),
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(14.dp)).background(pal.btnSoft).padding(14.dp),
                        decorationBox = { inner -> if (name.isEmpty()) Text(if (addTo) "Add a heading (optional)" else "Title", color = pal.muted, fontSize = 16.sp); inner() },
                    )
                }
                Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(pal.btnSoft).padding(4.dp)) {
                    listOf("New quick note", "Add to a note").forEachIndexed { i, t ->
                        val on = (i == 1) == addTo
                        Box(
                            Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(18.dp)).background(if (on) (if (pal.dark) Color.White else ink) else Color.Transparent)
                                .clickable { addTo = i == 1 },
                            contentAlignment = Alignment.Center,
                        ) { Text(t, color = if (on) (if (pal.dark) ink else Color.White) else pal.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
                    }
                }
                if (addTo) {
                    Column(Modifier.heightIn(max = 210.dp).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                        Store.notes.filter { it.trashedAt == null && !Gate.isLocked(it) }.take(40).forEach { n ->
                            Row(
                                Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp)).background(if (target == n.id) pal.selected else Color.Transparent)
                                    .clickable { target = n.id }.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) { Text(n.title.ifBlank { "Untitled" }, color = pal.text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(visible = saved.isNotEmpty(), modifier = Modifier.align(Alignment.Center), enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
            Text(saved, color = pal.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.glass(RoundedCornerShape(28.dp), pal, fill = Backdrop.panel(pal)).padding(horizontal = 24.dp, vertical = 16.dp))
        }
    }
}

/** "Quick reminder": the reminder editor over whatever is on screen, from a widget. */
class QuickReminderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.init(this); Sync.init(this); ThemeState.init(this); Reminders.init(this)
        setContent { CaptureTheme { QuickReminderSheet { finish() } } }
        blurBehind()
    }
}

@Composable
private fun QuickReminderSheet(onDone: () -> Unit) {
    val pal = LocalPal.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var saved by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Reminder?>(null) }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        pending?.let { Reminders.save(it); saved = whenText(it.next() ?: it.anchor, it.allDay) }
    }
    LaunchedEffect(saved) { if (saved != null) { delay(1100); onDone() } }
    BackHandler(onBack = onDone)
    val draft = remember { Reminder() }
    Box(
        Modifier.fillMaxSize().background(Backdrop.scrim()).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDone)
    ) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 14.dp).statusBarsPadding().navigationBarsPadding().imePadding()
                .glass(RoundedCornerShape(24.dp), pal, fill = Backdrop.panel(pal))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(20.dp),
        ) {
            val s = saved
            if (s != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Glyph(G.Bell, NotesBlue, 26.dp, false)
                    Text("Reminder set for $s", color = pal.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            } else ReminderEditor(
                pal, draft, isNew = true,
                onSave = { r ->
                    val granted = androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (granted) { Reminders.save(r); saved = whenText(r.next() ?: r.anchor, r.allDay) }
                    else { pending = r; askNotify.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
                },
                onDelete = onDone, onCancel = onDone,
            )
        }
    }
}
