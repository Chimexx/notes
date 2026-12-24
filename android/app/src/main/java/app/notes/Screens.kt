package app.notes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.haze
import kotlinx.coroutines.launch

private val Mark = Color(0xFFFFE27A)

@Composable
private fun ScreenHeader(title: String, pal: Pal, onBack: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 14.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBtn(G.Back, pal.text, onClick = onBack)
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.weight(1f))
        trailing()
    }
}

private fun highlight(text: String, q: String): AnnotatedString = buildAnnotatedString {
    if (q.isBlank()) { append(text); return@buildAnnotatedString }
    var i = 0
    while (i < text.length) {
        val at = text.indexOf(q, i, ignoreCase = true)
        if (at < 0) { append(text.substring(i)); break }
        append(text.substring(i, at))
        pushStyle(SpanStyle(background = Mark, color = CardInk))
        append(text.substring(at, at + q.length))
        pop()
        i = at + q.length
    }
}

private fun snippet(body: String, q: String): String {
    val flat = body.replace('\n', ' ').trim()
    val at = flat.indexOf(q, ignoreCase = true)
    if (at < 0) return flat.take(110)
    val from = (at - 30).coerceAtLeast(0)
    return (if (from > 0) "\u2026" else "") + flat.substring(from, (at + 90).coerceAtMost(flat.length))
}

// ---------- Search ----------

@Composable
fun SearchScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val pal = LocalPal.current
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf(0) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val tabs = listOf("All", "Notes", "Images", "PDFs")
    val q = query.trim()
    val results = if (q.isEmpty() || tab >= 2) emptyList() else Store.notes.filter { n ->
        n.trashedAt == null && !Gate.isLocked(n) && (n.title.contains(q, true) || n.body.contains(q, true))
    }.sortedByDescending { it.updatedAt }
    val fileHits = if (q.isEmpty() || tab == 1) emptyList() else Store.attachments.filter { a ->
        val n = Store.get(a.noteId)
        n != null && n.trashedAt == null && !Gate.isLocked(n) && (a.ocr.contains(q, true) || a.name.contains(q, true)) &&
            (tab == 0 || (tab == 2 && a.isImage) || (tab == 3 && a.isPdf))
    }
    val total = results.size + fileHits.size
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val ime = WindowInsets.ime.asPaddingValues().calculateBottomPadding()

    val haze = remember { dev.chrisbanes.haze.HazeState() }
    Box(Modifier.fillMaxSize().background(pal.screen)) {
        Column(Modifier.fillMaxSize().haze(haze).statusBarsPadding()) {
            ScreenHeader("Search", pal, onBack)
            Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tabs.forEachIndexed { i, t ->
                    val src = remember { MutableInteractionSource() }
                    Box(
                        Modifier.pressScale(src).height(44.dp).clip(RoundedCornerShape(22.dp))
                            .background(if (tab == i) NotesBlue else pal.btn)
                            .clickable(interactionSource = src, indication = null) { tab = i }.padding(horizontal = 17.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(t, color = if (tab == i) Color.White else pal.text, fontWeight = FontWeight.SemiBold) }
                }
            }
            if (q.isNotEmpty()) {
                Text("$total ${if (total == 1) "result" else "results"} for \u201c$q\u201d", color = pal.muted, fontSize = 14.sp,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp))
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(fileHits, key = { "f" + it.id }) { a ->
                    val src = remember { MutableInteractionSource() }
                    val note = Store.get(a.noteId)
                    val thumb = rememberThumb(a)
                    val inOcr = a.ocr.replace('\u000C', ' ').replace('\n', ' ')
                    Row(
                        Modifier.fillMaxWidth().pressScale(src).clip(RoundedCornerShape(20.dp)).background(pal.card)
                            .clickable(interactionSource = src, indication = null) { onOpen(a.noteId) }.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)).background(Color(0x14808080))) {
                            if (thumb != null) androidx.compose.foundation.Image(thumb, a.name, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(highlight(a.name.substringBeforeLast('.'), q), color = pal.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (a.isPdf) Text(highlight("\u201C" + snippet(inOcr, q) + "\u201D", q), color = pal.text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 2.dp))
                            else if (inOcr.isNotEmpty()) Text(highlight("Text in the picture: " + snippet(inOcr, q), q), color = pal.text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 2.dp))
                            val page = if (a.isPdf) Attach.pageOf(a.ocr, q) else 0
                            Text(
                                if (a.isPdf) "PDF" + (if (page > 0) ", page $page" else "") else (if (a.isImage) "Image" else a.ext.uppercase()) + " in ${note?.title?.ifBlank { "Untitled" } ?: "a note"}",
                                color = pal.muted, fontSize = 13.sp,
                            )
                        }
                    }
                }
                items(results, key = { it.id }) { n ->
                    val src = remember { MutableInteractionSource() }
                    Row(
                        Modifier.fillMaxWidth().pressScale(src).clip(RoundedCornerShape(20.dp)).background(pal.card)
                            .clickable(interactionSource = src, indication = null) { onOpen(n.id) }.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(84.dp).clip(RoundedCornerShape(12.dp)).background(PaperColors[n.paper % PaperColors.size]).padding(9.dp)) {
                            Text(plainPreview(n.body), color = CardInk, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 4, overflow = TextOverflow.Clip)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(highlight(n.title.ifBlank { "Untitled" }, q), color = pal.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(highlight(snippet(plainPreview(n.body), q), q), color = pal.text, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(vertical = 2.dp))
                            val nb = Store.notebooks.firstOrNull { it.id == n.notebookId }?.name
                            Text(if (n.quick) "Quick note" else if (nb != null) "Note in $nb" else "Note", color = pal.muted, fontSize = 13.sp)
                        }
                    }
                }
                item {
                    Text("Locked notes are not searched until you unlock them. Pictures and PDFs are read on your phone.", color = pal.muted, fontSize = 14.sp,
                        modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 110.dp))
                }
            }
        }
        val barBottom = if (ime > bottom) ime + 8.dp else bottom + 18.dp
        Row(
            Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = barBottom).fillMaxWidth().height(56.dp)
                .frosted(RoundedCornerShape(28.dp), pal, haze)
                .padding(start = 20.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Glyph(G.Search, pal.text, 21.dp)
            BasicTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                textStyle = TextStyle(color = pal.text, fontSize = 17.sp, fontWeight = FontWeight.Medium),
                cursorBrush = SolidColor(NotesBlue),
                modifier = Modifier.weight(1f).focusRequester(focus),
                decorationBox = { inner ->
                    if (query.isEmpty()) Text("Search notes and files", color = pal.muted, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    inner()
                },
            )
            if (query.isNotEmpty()) IconBtn(G.Close, pal.text, 20.dp) { query = "" }
        }
    }
}

// ---------- Trash ----------

private const val DayMs = 24L * 60 * 60 * 1000

@Composable
fun TrashScreen(onBack: () -> Unit) {
    val pal = LocalPal.current
    var confirm by remember { mutableStateOf(false) }
    val trashed = Store.notes.filter { it.trashedAt != null }.sortedByDescending { it.trashedAt }
    Box(Modifier.fillMaxSize().background(pal.screen)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ScreenHeader("Trash", pal, onBack) {
                if (trashed.isNotEmpty()) {
                    val src = remember { MutableInteractionSource() }
                    Box(
                        Modifier.pressScale(src).height(44.dp).clickable(interactionSource = src, indication = null) { confirm = true }.padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("Empty trash", color = pal.danger, fontWeight = FontWeight.SemiBold) }
                }
            }
            Text(
                "Notes are deleted for good after 30 days, on your phone, your Mac and Google Drive.",
                color = pal.muted, fontSize = 15.sp, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 18.dp),
            )
            LazyColumn(Modifier.weight(1f).padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (trashed.isEmpty()) item { Text("Trash is empty", color = pal.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 60.dp)) }
                items(trashed, key = { it.id }) { n ->
                    val left = (30 - ((System.currentTimeMillis() - (n.trashedAt ?: 0L)) / DayMs)).coerceIn(0L, 30L)
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(pal.card).padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(width = 58.dp, height = 66.dp).clip(RoundedCornerShape(10.dp)).background(PaperColors[n.paper % PaperColors.size]).padding(7.dp)) {
                            Text(plainPreview(n.body), color = CardInk, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 4, overflow = TextOverflow.Clip)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(n.title.ifBlank { "Untitled" }, color = pal.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("$left ${if (left == 1L) "day" else "days"} left", color = pal.muted, fontSize = 14.sp)
                        }
                        SmallPill("Restore", pal) { Store.restore(n.id) }
                    }
                }
            }
        }
        if (confirm) {
            ConfirmSheet(pal, "Empty trash?", "${trashed.size} ${if (trashed.size == 1) "note" else "notes"} will be deleted for good. This can't be undone.", "Delete all",
                onConfirm = { Store.emptyTrash() }, onDismiss = { confirm = false })
        }
    }
}

// ---------- Settings ----------

@Composable
private fun SettingRow(icon: G, title: String, sub: String, pal: Pal, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Glyph(icon, pal.accent, 22.dp)
        Column(Modifier.weight(1f)) {
            Text(title, color = pal.text, fontWeight = FontWeight.SemiBold)
            Text(sub, color = pal.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        action()
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val pal = LocalPal.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var mdNote by remember { androidx.compose.runtime.mutableStateOf("") }
    val importer = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) { mdNote = "Importing…"; scope.launch { mdNote = MdFiles.importFiles(context, uris).imported() } } }
    val folderIn = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { tree -> if (tree != null) { mdNote = "Importing…"; scope.launch { mdNote = MdFiles.importFolder(context, tree).imported() } } }
    val exportScope = androidx.compose.runtime.rememberCoroutineScope()
    val exporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { tree ->
        if (tree != null) exportScope.launch {
            mdNote = "Exporting…"
            mdNote = MdFiles.export(context, tree, Store.notes.filter { it.trashedAt == null }).exported()
        }
    }
    Box(Modifier.fillMaxSize().background(pal.screen)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            ScreenHeader("Settings", pal, onBack)
            Text("Sync", color = pal.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 22.dp, top = 14.dp, bottom = 6.dp))
            Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(pal.card).padding(horizontal = 16.dp, vertical = 6.dp)) {
                val sub = if (!Sync.signedIn) Sync.status.ifBlank { "Not signed in" } else (Sync.email ?: "Signed in") + ", " + (if (Sync.syncing) "syncing" else Sync.status.replaceFirstChar { it.lowercase() })
                SettingRow(G.Sync, "Google Drive", sub, pal) {
                    if (Sync.signedIn) SmallPill("Sync now", pal) { scope.launch { Sync.syncNow(context) } }
                    else SmallPill("Sign in", pal) { Gate.require("Sign in to Notes") { scope.launch { Sync.signIn(context) } } }
                }
                if (Sync.signedIn) {
                    SettingRow(G.Close, "Sign out", "Your notes stay on this phone", pal) { SmallPill("Sign out", pal) { Sync.signOut(context) } }
                }
            }
            Text("Import and export", color = pal.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 22.dp, top = 18.dp, bottom = 6.dp))
            Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(pal.card).padding(horizontal = 16.dp, vertical = 6.dp)) {
                if (mdNote.isNotEmpty()) Text(mdNote, color = pal.text, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(pal.btnSoft).padding(horizontal = 14.dp, vertical = 10.dp))
                SettingRow(G.Folder, "Import a folder", "An Obsidian vault or any folder of Markdown files, with its pictures", pal) {
                    SmallPill("Choose", pal) { folderIn.launch(null) }
                }
                SettingRow(G.Down, "Import files", "Single .md or .txt files", pal) {
                    SmallPill("Choose", pal) { importer.launch(arrayOf("text/markdown", "text/plain", "text/*", "application/octet-stream")) }
                }
                SettingRow(G.Up, "Export all notes", "A Markdown folder that opens in Obsidian. Locked notes are included, unlocked.", pal) {
                    SmallPill("Export", pal) { Gate.require("Export all notes") { exporter.launch(null) } }
                }
            }
            Text("Reminders", color = pal.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 22.dp, top = 18.dp, bottom = 6.dp))
            Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(pal.card).padding(horizontal = 16.dp, vertical = 6.dp)) {
                remember { MorningSummary.init(context) }
                SettingRow(G.Bell, "Morning summary", "Today's reminders and tomorrow's birthdays, each morning", pal) {
                    ToggleSwitch(MorningSummary.on, pal) { MorningSummary.set(context, on = it) }
                }
                if (MorningSummary.on) Row(Modifier.fillMaxWidth().padding(bottom = 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(6, 7, 8, 9, 10).forEach { h ->
                        val on = MorningSummary.hour == h
                        Box(
                            Modifier.height(36.dp).clip(RoundedCornerShape(18.dp)).background(if (on) NotesBlue else pal.btn)
                                .clickable { MorningSummary.set(context, hour = h) }.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text(Dates.time(h), color = if (on) Color.White else pal.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
            Text("Appearance", color = pal.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 22.dp, top = 18.dp, bottom = 6.dp))
            Row(
                Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(pal.card).padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("System", "Light", "Dark").forEachIndexed { i, t ->
                    val src = remember { MutableInteractionSource() }
                    Box(
                        Modifier.pressScale(src).height(44.dp).clip(RoundedCornerShape(22.dp))
                            .background(if (ThemeState.mode == i) NotesBlue else pal.btn)
                            .clickable(interactionSource = src, indication = null) { ThemeState.set(i) }.padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(t, color = if (ThemeState.mode == i) Color.White else pal.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
                }
            }
            Text("About", color = pal.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 22.dp, top = 18.dp, bottom = 6.dp))
            val version = remember {
                try { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "" } catch (_: Exception) { "" }
            }
            Column(Modifier.padding(horizontal = 14.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(pal.card)) {
                @Composable
                fun row(label: String, value: String, link: Boolean = false, onClick: (() -> Unit)? = null) {
                    Row(
                        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, color = pal.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        Text(value, color = if (link) NotesBlue else pal.muted, fontSize = 15.sp)
                    }
                }
                row("Version", version)
                row("Developer", "Chimezie")
                row("Contact", "mezie.cjo@gmail.com", link = true) {
                    try {
                        context.startActivity(android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:mezie.cjo@gmail.com"))
                            .putExtra(android.content.Intent.EXTRA_SUBJECT, "Notes app"))
                    } catch (_: Exception) {}
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

// ---------- Sign in ----------

@Composable
fun SignInScreen() {
    val pal = LocalPal.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().background(pal.screen)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(start = 28.dp, end = 28.dp, bottom = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(128.dp).clip(RoundedCornerShape(40.dp)).background(NotesBlue)) {
                    Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = "Notes app icon", modifier = Modifier.fillMaxSize())
                }
                Text("Notes", color = pal.text, fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 28.dp, bottom = 8.dp))
                Text("Your notes, on your phone and your Mac, kept in your own Google Drive.", color = pal.muted, fontSize = 17.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.width(290.dp))
            }
            val src = remember { MutableInteractionSource() }
            Box(
                Modifier.fillMaxWidth().height(56.dp).pressScale(src).clip(RoundedCornerShape(28.dp))
                    .background(if (pal.dark) Color.White else CardInk)
                    .clickable(interactionSource = src, indication = null) { Gate.require("Sign in to Notes") { scope.launch { Sync.signIn(context) } } },
                contentAlignment = Alignment.Center,
            ) { Text("Continue with Google", color = if (pal.dark) CardInk else Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
            if (Sync.status != "Not signed in" && !Sync.signedIn) {
                Text(Sync.status, color = pal.danger, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
            }
            Text("Notes can only open the files it creates in your Drive.", color = pal.muted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 16.dp))
        }
    }
}
