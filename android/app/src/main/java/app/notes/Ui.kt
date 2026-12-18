package app.notes

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CardText = Color(0xFF3A424C)
private val Danger = Color(0xFFFF6B6B)
private val Gold = Color(0xFFE8A200)

// ---------- building blocks (no system dialogs or menus anywhere) ----------

@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val pal = LocalPal.current
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    BackHandler(onBack = onDismiss)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (pal.dark) 0.45f else 0.3f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss)
    ) {
        AnimatedVisibility(
            visible = shown,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween<IntOffset>(260)) { it } + fadeIn(tween(200)),
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(pal.glass)
                    .border(1.dp, pal.divider, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                    .navigationBarsPadding().imePadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally).width(36.dp).height(4.dp).clip(CircleShape).background(pal.divider))
                Spacer(Modifier.height(16.dp))
                content()
            }
        }
    }
}

@Composable
private fun PillButton(text: String, filled: Boolean, color: Color = NotesBlue, enabled: Boolean = true, onClick: () -> Unit) {
    val pal = LocalPal.current
    val textColor = when {
        filled -> Color.White
        color == NotesBlue -> pal.text
        else -> color
    }
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (filled) color.copy(alpha = if (enabled) 1f else 0.35f) else pal.chip)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = textColor, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
}

@Composable
private fun SelectChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val pal = LocalPal.current
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) NotesBlue else pal.chip)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp)
    ) { Text(text, fontSize = 14.sp, color = if (selected) Color.White else pal.text) }
}

@Composable
private fun SheetTitle(text: String) {
    Text(text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = LocalPal.current.text, modifier = Modifier.padding(bottom = 14.dp))
}

@Composable
private fun SheetLabel(text: String) {
    Text(text, fontSize = 13.sp, color = LocalPal.current.muted, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
}

@Composable
private fun MenuRow(icon: G, label: String, count: Int?, selected: Boolean, onClick: () -> Unit) {
    val pal = LocalPal.current
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 1.dp).fillMaxWidth().height(46.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) NotesBlue.copy(alpha = if (pal.dark) 0.34f else 0.16f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon, pal.text, 22.dp)
        Spacer(Modifier.width(16.dp))
        Text(label, fontSize = 16.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = pal.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null) Text("$count", fontSize = 13.sp, color = pal.muted)
    }
}

// ---------- screens ----------

@Composable
fun NotesApp() {
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    val note = openId?.let { Store.get(it) }
    if (note != null) {
        BackHandler { openId = null }
        Editor(note.id) { openId = null }
    } else {
        Home { openId = it }
    }
}

private fun inSection(n: Note, section: String): Boolean = when {
    section == "trash" -> n.trashedAt != null
    n.trashedAt != null -> false
    section == "fav" -> n.favorite
    section == "quick" -> n.quick
    section == "locked" || section == "attach" -> false   // arrive with locking and attachments
    section.startsWith("nb:") -> n.notebookId == section.removePrefix("nb:")
    else -> true
}

@Composable
private fun Home(onOpen: (String) -> Unit) {
    val pal = LocalPal.current
    var section by rememberSaveable { mutableStateOf("all") }
    var colorFilter by rememberSaveable { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var trashTarget by remember { mutableStateOf<Note?>(null) }
    var syncSheet by remember { mutableStateOf(false) }
    var manage by remember { mutableStateOf(false) }
    var editNotebook by remember { mutableStateOf<Notebook?>(null) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    BackHandler(enabled = drawer.isOpen || searching || section != "all") {
        when {
            drawer.isOpen -> scope.launch { drawer.close() }
            searching -> { searching = false; query = "" }
            else -> section = "all"
        }
    }

    val notes = Store.notes.filter { n ->
        inSection(n, section) && (colorFilter == 0 || n.label == colorFilter) &&
            (query.isBlank() || n.title.contains(query, true) || n.body.contains(query, true))
    }
    fun count(s: String) = Store.notes.count { inSection(it, s) }

    val title = when {
        section == "fav" -> "Favorites"
        section == "quick" -> "Quick notes"
        section == "locked" -> "Locked notes"
        section == "attach" -> "Attachments"
        section == "trash" -> "Trash"
        section.startsWith("nb:") -> Store.notebooks.firstOrNull { it.id == section.removePrefix("nb:") }?.name ?: "Notes"
        else -> "All notes"
    }

    val anySheet = trashTarget != null || syncSheet || manage || editNotebook != null
    val blurRadius by animateDpAsState(
        if (drawer.targetValue == DrawerValue.Open || anySheet) 18.dp else 0.dp, tween(240), label = "blur",
    )

    ModalNavigationDrawer(
        drawerState = drawer,
        scrimColor = Color.Black.copy(alpha = if (pal.dark) 0.35f else 0.2f),
        drawerContent = {
            Column(
                Modifier.fillMaxHeight().statusBarsPadding().navigationBarsPadding().padding(12.dp).width(304.dp)
                    .clip(RoundedCornerShape(30.dp)).background(pal.glass)
                    .border(1.dp, pal.divider, RoundedCornerShape(30.dp)),
            ) {
                Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 10.dp, top = 18.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Notes", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.weight(1f))
                    IconButton(onClick = { ThemeState.set(if (pal.dark) 1 else 2) }) {
                        Glyph(if (pal.dark) G.Sun else G.Moon, pal.text, 22.dp)
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    fun go(s: String) { section = s; scope.launch { drawer.close() } }
                    MenuRow(G.Note, "All notes", count("all"), section == "all") { go("all") }
                    MenuRow(G.Star, "Favorites", count("fav"), section == "fav") { go("fav") }
                    MenuRow(G.Bolt, "Quick notes", count("quick"), section == "quick") { go("quick") }
                    MenuRow(G.Lock, "Locked notes", count("locked"), section == "locked") { go("locked") }
                    MenuRow(G.Clip, "Attachments", count("attach"), section == "attach") { go("attach") }
                    MenuRow(G.Trash, "Trash", count("trash"), section == "trash") { go("trash") }
                    Box(Modifier.padding(horizontal = 26.dp, vertical = 10.dp).fillMaxWidth().height(1.dp).background(pal.divider))
                    Store.notebooks.forEach { nb ->
                        MenuRow(G.Folder, nb.name, count("nb:${nb.id}"), section == "nb:${nb.id}") { go("nb:${nb.id}") }
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier.padding(horizontal = 24.dp).fillMaxWidth().height(46.dp).clip(RoundedCornerShape(50))
                            .background(pal.chip).clickable { scope.launch { drawer.close() }; manage = true },
                        contentAlignment = Alignment.Center,
                    ) { Text("Manage notebooks", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = pal.text) }
                    Spacer(Modifier.height(12.dp))
                }
                Row(
                    Modifier.fillMaxWidth().clickable { scope.launch { drawer.close() }; syncSheet = true }
                        .padding(horizontal = 26.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(G.Sync, if (Sync.signedIn) pal.muted else NotesBlue, 18.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (!Sync.signedIn) "Sign in to sync" else if (Sync.syncing) "Syncing…" else Sync.status,
                        fontSize = 13.sp, color = if (Sync.signedIn) pal.muted else NotesBlue, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        },
    ) {
        Box(Modifier.fillMaxSize().background(pal.screen)) {
            Box(Modifier.fillMaxSize().blur(blurRadius)) {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, "Menu", tint = pal.text) }
                        if (searching) {
                            BasicTextField(
                                value = query, onValueChange = { query = it }, singleLine = true,
                                textStyle = TextStyle(color = pal.text, fontSize = 18.sp),
                                cursorBrush = SolidColor(NotesBlue),
                                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                                decorationBox = { inner ->
                                    if (query.isEmpty()) Text("Search notes", color = pal.muted, fontSize = 18.sp)
                                    inner()
                                },
                            )
                            Box(Modifier.clip(RoundedCornerShape(50)).clickable { searching = false; query = "" }.padding(12.dp)) {
                                Text("Cancel", color = NotesBlue, fontSize = 15.sp)
                            }
                        } else {
                            Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = pal.text,
                                modifier = Modifier.weight(1f).padding(start = 8.dp))
                            if (section == "trash" && notes.isNotEmpty()) {
                                Box(Modifier.clip(RoundedCornerShape(50)).clickable { Store.emptyTrash() }.padding(12.dp)) {
                                    Text("Empty", color = Danger, fontSize = 15.sp)
                                }
                            }
                            IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Search", tint = pal.text) }
                        }
                    }
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SelectChip("All", colorFilter == 0) { colorFilter = 0 }
                        LabelColors.forEachIndexed { i, c ->
                            val sel = colorFilter == i + 1
                            Box(
                                Modifier.size(28.dp).clip(CircleShape).background(c)
                                    .then(if (sel) Modifier.border(BorderStroke(2.5.dp, pal.text), CircleShape) else Modifier)
                                    .clickable { colorFilter = if (sel) 0 else i + 1 }
                            )
                        }
                    }
                    if (notes.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                when (section) {
                                    "trash" -> "Trash is empty"
                                    "locked", "attach" -> "Nothing here yet"
                                    else -> "No notes here yet. Tap + to write one."
                                },
                                color = pal.muted,
                            )
                        }
                    } else {
                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Fixed(2),
                            contentPadding = PaddingValues(12.dp, 8.dp, 12.dp, 110.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalItemSpacing = 10.dp,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(notes, key = { it.id }) { n ->
                                NoteCard(n) { if (n.trashedAt != null) trashTarget = n else onOpen(n.id) }
                            }
                        }
                    }
                }
                if (section != "trash" && section != "locked" && section != "attach") {
                    FloatingActionButton(
                        onClick = {
                            val nbId = if (section.startsWith("nb:")) section.removePrefix("nb:") else null
                            onOpen(Store.create(nbId, quick = section == "quick").id)
                        },
                        shape = RoundedCornerShape(20.dp),
                        containerColor = NotesBlue, contentColor = Color.White,
                        modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp),
                    ) { Icon(Icons.Filled.Add, "New note") }
                }
            }

            trashTarget?.let { n ->
                Sheet(onDismiss = { trashTarget = null }) {
                    SheetTitle(n.title.ifBlank { "Untitled" })
                    Text(plainPreview(n.body).take(120), color = pal.muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Restore", filled = true) { Store.restore(n.id); trashTarget = null }
                        PillButton("Delete forever", filled = false, color = Danger) { Store.deleteForever(n.id); trashTarget = null }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            if (manage) {
                Sheet(onDismiss = { manage = false }) {
                    SheetTitle("Manage notebooks")
                    if (Store.notebooks.isEmpty()) {
                        Text("You have no notebooks yet.", color = pal.muted, fontSize = 15.sp)
                        Spacer(Modifier.height(10.dp))
                    }
                    Store.notebooks.forEach { nb ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .clickable { manage = false; editNotebook = nb }.padding(vertical = 12.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Glyph(G.Folder, pal.text, 22.dp)
                            Spacer(Modifier.width(14.dp))
                            Text(nb.name, color = pal.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                            Text("Edit", color = pal.muted, fontSize = 14.sp)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    PillButton("New notebook", filled = true) { manage = false; editNotebook = Notebook("", "") }
                    Spacer(Modifier.height(8.dp))
                }
            }

            editNotebook?.let { nb ->
                var name by remember(nb.id) { mutableStateOf(nb.name) }
                Sheet(onDismiss = { editNotebook = null }) {
                    SheetTitle(if (nb.id.isEmpty()) "New notebook" else "Edit notebook")
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(pal.chip).padding(16.dp)) {
                        BasicTextField(
                            value = name, onValueChange = { name = it }, singleLine = true,
                            textStyle = TextStyle(color = pal.text, fontSize = 18.sp), cursorBrush = SolidColor(NotesBlue),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner -> if (name.isEmpty()) Text("Notebook name", color = pal.muted, fontSize = 18.sp); inner() },
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Save", filled = true, enabled = name.isNotBlank()) {
                            if (nb.id.isEmpty()) Store.addNotebook(name) else Store.renameNotebook(nb.id, name)
                            editNotebook = null
                        }
                        if (nb.id.isNotEmpty()) {
                            PillButton("Delete", filled = false, color = Danger) {
                                if (section == "nb:${nb.id}") section = "all"
                                Store.deleteNotebook(nb.id)
                                editNotebook = null
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            if (syncSheet) {
                Sheet(onDismiss = { syncSheet = false }) {
                    SheetTitle("Google Drive sync")
                    if (!Sync.signedIn) {
                        Text(
                            "Sign in to keep your notes in step with your Mac. They are saved as Markdown files in a folder named Notes in your Drive.",
                            color = pal.muted, fontSize = 15.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(Sync.status, color = pal.muted, fontSize = 13.sp)
                        Spacer(Modifier.height(18.dp))
                        PillButton("Continue with Google", filled = true) { scope.launch { Sync.signIn(context) } }
                    } else {
                        Text(Sync.email ?: "Signed in", color = pal.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(4.dp))
                        Text(if (Sync.syncing) "Syncing…" else Sync.status, color = pal.muted, fontSize = 14.sp)
                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PillButton("Sync now", filled = true) { scope.launch { Sync.syncNow(context) } }
                            PillButton("Sign out", filled = false, color = Danger) { Sync.signOut(); syncSheet = false }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun NoteCard(n: Note, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(PaperColors[n.paper % PaperColors.size]).clickable(onClick = onClick).padding(14.dp)
    ) {
        if (n.title.isNotBlank()) {
            Text(n.title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
        }
        if (n.body.isNotBlank()) {
            Text(plainPreview(n.body), color = CardText, fontSize = 14.sp, maxLines = 7, overflow = TextOverflow.Ellipsis)
        }
        if (n.title.isBlank() && n.body.isBlank()) Text("Empty note", color = CardText, fontSize = 14.sp)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(n.updatedAt)), color = CardText, fontSize = 12.sp, modifier = Modifier.weight(1f))
            if (n.label > 0) Box(Modifier.size(10.dp).clip(CircleShape).background(LabelColors[n.label - 1]))
            if (n.favorite) Icon(Icons.Filled.Star, "Favorite", tint = Gold, modifier = Modifier.padding(start = 6.dp).size(16.dp))
        }
    }
}

@Composable
private fun Editor(id: String, onClose: () -> Unit) {
    val pal = LocalPal.current
    val live = Store.get(id) ?: return
    var title by remember(id) { mutableStateOf(live.title) }
    var bodyTf by remember(id) { mutableStateOf(TextFieldValue(live.body)) }
    var options by remember { mutableStateOf(false) }
    val paper = PaperColors[live.paper % PaperColors.size]
    val mdStyle = remember { MarkdownTransformation(Ink, NotesBlue) }

    // The paper is always light, so the status bar icons must be dark here.
    val view = LocalView.current
    val window = (view.context as? Activity)?.window
    DisposableEffect(window) {
        val ctrl = window?.let { WindowCompat.getInsetsController(it, view) }
        ctrl?.isAppearanceLightStatusBars = true
        onDispose { ctrl?.isAppearanceLightStatusBars = !ThemeState.isDark }
    }

    fun save() {
        val cur = Store.get(id) ?: return
        if (cur.title != title || cur.body != bodyTf.text) Store.update(cur.copy(title = title, body = bodyTf.text))
    }

    fun edit(f: (Note) -> Note) {
        val cur = Store.get(id) ?: return
        Store.update(f(cur.copy(title = title, body = bodyTf.text)))
    }

    LaunchedEffect(title, bodyTf.text) { delay(600); save() }
    DisposableEffect(id) {
        onDispose {
            if (Store.get(id) != null) {
                if (title.isBlank() && bodyTf.text.isBlank()) Store.deleteForever(id) else save()
            }
        }
    }

    Box(Modifier.fillMaxSize().background(paper)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, "Back", tint = Ink) }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { edit { it.copy(favorite = !it.favorite) } }) {
                    Icon(Icons.Filled.Star, "Favorite", tint = if (live.favorite) Gold else Ink.copy(alpha = 0.3f))
                }
                IconButton(onClick = { options = true }) { Icon(Icons.Filled.MoreVert, "Options", tint = Ink) }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                BasicTextField(
                    value = title, onValueChange = { title = it },
                    textStyle = TextStyle(color = Ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
                    cursorBrush = SolidColor(NotesBlue), modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        if (title.isEmpty()) Text("Title", color = Ink.copy(alpha = 0.4f), fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                        inner()
                    },
                )
                Spacer(Modifier.height(12.dp))
                BasicTextField(
                    value = bodyTf, onValueChange = { bodyTf = it },
                    textStyle = TextStyle(color = Ink, fontSize = 17.sp, lineHeight = 1.5.em),
                    cursorBrush = SolidColor(NotesBlue),
                    visualTransformation = mdStyle,
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 400.dp),
                    decorationBox = { inner ->
                        if (bodyTf.text.isEmpty()) Text("Write in Markdown", color = Ink.copy(alpha = 0.4f), fontSize = 17.sp)
                        inner()
                    },
                )
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                @Composable
                fun Tool(label: String, weight: FontWeight = FontWeight.Medium, onClick: () -> Unit) {
                    Box(
                        Modifier.clip(RoundedCornerShape(12.dp)).background(Ink.copy(alpha = 0.08f))
                            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp)
                    ) { Text(label, color = Ink, fontSize = 15.sp, fontWeight = weight) }
                }
                Tool("H") { bodyTf = mdPrefixLine(bodyTf, "# ") }
                Tool("B", FontWeight.Bold) { bodyTf = mdWrap(bodyTf, "**") }
                Tool("I") { bodyTf = mdWrap(bodyTf, "*") }
                Tool("List") { bodyTf = mdPrefixLine(bodyTf, "- ") }
                Tool("Checklist") { bodyTf = mdPrefixLine(bodyTf, "- [ ] ") }
                Tool("Quote") { bodyTf = mdPrefixLine(bodyTf, "> ") }
                Tool("Code") { bodyTf = mdWrap(bodyTf, "`") }
            }
        }

        if (options) {
            Sheet(onDismiss = { options = false }) {
                SheetTitle("Note options")
                SheetLabel("Color label")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).border(2.dp, if (live.label == 0) pal.text else pal.divider, CircleShape)
                            .clickable { edit { it.copy(label = 0) } }
                    )
                    LabelColors.forEachIndexed { i, c ->
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(c)
                                .then(if (live.label == i + 1) Modifier.border(3.dp, pal.text, CircleShape) else Modifier)
                                .clickable { edit { it.copy(label = i + 1) } }
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                SheetLabel("Notebook")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectChip("None", live.notebookId == null) { edit { it.copy(notebookId = null) } }
                    Store.notebooks.forEach { nb ->
                        SelectChip(nb.name, live.notebookId == nb.id) { edit { it.copy(notebookId = nb.id) } }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(pal.chip)
                        .clickable { options = false; save(); Store.trash(id); onClose() }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(G.Trash, Danger, 22.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Move to trash", color = Danger, fontSize = 16.sp)
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
