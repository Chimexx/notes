package app.notes

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Muted = Color(0xFFB8C0CC)
private val CardText = Color(0xFF3A424C)
private val PanelBg = Color(0xFF171C23)
private val Chip = Color(0xFF232A33)
private val Danger = Color(0xFFFF6B6B)
private val Gold = Color(0xFFE8A200)

// ---------- small building blocks (no system dialogs or menus anywhere) ----------

@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    BackHandler(onBack = onDismiss)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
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
                    .background(PanelBg)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
                    .navigationBarsPadding().imePadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally).width(36.dp).height(4.dp).clip(CircleShape).background(Color(0xFF3A424C)))
                Spacer(Modifier.height(16.dp))
                content()
            }
        }
    }
}

@Composable
private fun PillButton(text: String, filled: Boolean, color: Color = NotesBlue, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (filled) color.copy(alpha = if (enabled) 1f else 0.35f) else Chip)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (filled) Color.White else if (color == NotesBlue) Color.White else color, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
}

@Composable
private fun SelectChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) NotesBlue else Chip)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp)
    ) { Text(text, fontSize = 14.sp, color = Color.White) }
}

@Composable
private fun DrawerRow(label: String, selected: Boolean, accent: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.padding(horizontal = 12.dp, vertical = 2.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (selected) NotesBlue.copy(alpha = 0.22f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp)
    ) {
        Text(label, fontSize = 16.sp, color = if (accent) NotesBlue else Color.White,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun SheetTitle(text: String) {
    Text(text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(bottom = 14.dp))
}

@Composable
private fun SheetLabel(text: String) {
    Text(text, fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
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

@Composable
private fun Home(onOpen: (String) -> Unit) {
    var section by rememberSaveable { mutableStateOf("all") }
    var colorFilter by rememberSaveable { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var newNotebook by remember { mutableStateOf(false) }
    var syncSheet by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var trashTarget by remember { mutableStateOf<Note?>(null) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    BackHandler(enabled = drawer.isOpen || searching || section != "all") {
        when {
            drawer.isOpen -> scope.launch { drawer.close() }
            searching -> { searching = false; query = "" }
            else -> section = "all"
        }
    }

    val notes = Store.notes.filter { n ->
        val inSection = when {
            section == "trash" -> n.trashedAt != null
            n.trashedAt != null -> false
            section == "fav" -> n.favorite
            section == "quick" -> n.quick
            section.startsWith("nb:") -> n.notebookId == section.removePrefix("nb:")
            else -> true
        }
        inSection &&
            (colorFilter == 0 || n.label == colorFilter) &&
            (query.isBlank() || n.title.contains(query, true) || n.body.contains(query, true))
    }

    val title = when {
        section == "fav" -> "Favorites"
        section == "quick" -> "Quick notes"
        section == "trash" -> "Trash"
        section.startsWith("nb:") -> Store.notebooks.firstOrNull { it.id == section.removePrefix("nb:") }?.name ?: "Notes"
        else -> "All notes"
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        scrimColor = Color.Black.copy(alpha = 0.5f),
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = Color(0xFF12161C),
                drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
            ) {
                Text("Notes", fontSize = 28.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(28.dp, 48.dp, 24.dp, 20.dp))
                fun go(s: String) { section = s; scope.launch { drawer.close() } }
                DrawerRow("All notes", section == "all") { go("all") }
                DrawerRow("Favorites", section == "fav") { go("fav") }
                DrawerRow("Quick notes", section == "quick") { go("quick") }
                Spacer(Modifier.height(10.dp))
                Text("Notebooks", fontSize = 13.sp, color = Muted, modifier = Modifier.padding(start = 28.dp, bottom = 4.dp))
                Store.notebooks.forEach { nb ->
                    DrawerRow(nb.name, section == "nb:${nb.id}") { go("nb:${nb.id}") }
                }
                DrawerRow("New notebook", false, accent = true) { scope.launch { drawer.close() }; newNotebook = true }
                Spacer(Modifier.height(10.dp))
                DrawerRow("Trash", section == "trash") { go("trash") }
                HorizontalDivider(Modifier.padding(vertical = 10.dp, horizontal = 24.dp), color = Color(0xFF2A313B))
                DrawerRow(
                    if (Sync.signedIn) "Google Drive: ${Sync.status}" else "Sign in to sync",
                    false, accent = !Sync.signedIn,
                ) { scope.launch { drawer.close() }; syncSheet = true }
            }
        },
    ) {
        Box(Modifier.fillMaxSize().background(Screen)) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, "Menu", tint = Color.White) }
                    if (searching) {
                        BasicTextField(
                            value = query, onValueChange = { query = it }, singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 18.sp),
                            cursorBrush = SolidColor(NotesBlue),
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            decorationBox = { inner ->
                                if (query.isEmpty()) Text("Search notes", color = Muted, fontSize = 18.sp)
                                inner()
                            },
                        )
                        Box(Modifier.clip(RoundedCornerShape(50)).clickable { searching = false; query = "" }.padding(12.dp)) {
                            Text("Cancel", color = NotesBlue, fontSize = 15.sp)
                        }
                    } else {
                        Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                            modifier = Modifier.weight(1f).padding(start = 8.dp))
                        if (section == "trash" && notes.isNotEmpty()) {
                            Box(Modifier.clip(RoundedCornerShape(50)).clickable { Store.emptyTrash() }.padding(12.dp)) {
                                Text("Empty", color = Danger, fontSize = 15.sp)
                            }
                        }
                        IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Search", tint = Color.White) }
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
                                .then(if (sel) Modifier.border(BorderStroke(2.5.dp, Color.White), CircleShape) else Modifier)
                                .clickable { colorFilter = if (sel) 0 else i + 1 }
                        )
                    }
                }
                if (notes.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(if (section == "trash") "Trash is empty" else "No notes here yet. Tap + to write one.", color = Muted)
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
            if (section != "trash") {
                FloatingActionButton(
                    onClick = {
                        val nbId = if (section.startsWith("nb:")) section.removePrefix("nb:") else null
                        onOpen(Store.create(nbId).id)
                    },
                    shape = RoundedCornerShape(20.dp),
                    containerColor = NotesBlue, contentColor = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp),
                ) { Icon(Icons.Filled.Add, "New note") }
            }

            trashTarget?.let { n ->
                Sheet(onDismiss = { trashTarget = null }) {
                    SheetTitle(n.title.ifBlank { "Untitled" })
                    Text(plainPreview(n.body).take(120), color = Muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Restore", filled = true) { Store.restore(n.id); trashTarget = null }
                        PillButton("Delete forever", filled = false, color = Danger) { Store.deleteForever(n.id); trashTarget = null }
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
                            color = Muted, fontSize = 15.sp,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(Sync.status, color = Muted, fontSize = 13.sp)
                        Spacer(Modifier.height(18.dp))
                        PillButton("Continue with Google", filled = true) { scope.launch { Sync.signIn(context) } }
                    } else {
                        Text(Sync.email ?: "Signed in", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(4.dp))
                        Text(if (Sync.syncing) "Syncing…" else Sync.status, color = Muted, fontSize = 14.sp)
                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PillButton("Sync now", filled = true) { scope.launch { Sync.syncNow(context) } }
                            PillButton("Sign out", filled = false, color = Danger) { Sync.signOut(); syncSheet = false }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            if (newNotebook) {
                var name by remember { mutableStateOf("") }
                Sheet(onDismiss = { newNotebook = false }) {
                    SheetTitle("New notebook")
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Chip).padding(16.dp)) {
                        BasicTextField(
                            value = name, onValueChange = { name = it }, singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 18.sp), cursorBrush = SolidColor(NotesBlue),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { inner -> if (name.isEmpty()) Text("Notebook name", color = Muted, fontSize = 18.sp); inner() },
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    PillButton("Create", filled = true, enabled = name.isNotBlank()) { Store.addNotebook(name); newNotebook = false }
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
    val live = Store.get(id) ?: return
    var title by remember(id) { mutableStateOf(live.title) }
    var bodyTf by remember(id) { mutableStateOf(TextFieldValue(live.body)) }
    var options by remember { mutableStateOf(false) }
    val paper = PaperColors[live.paper % PaperColors.size]
    val mdStyle = remember { MarkdownTransformation(Ink, NotesBlue) }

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
            // Markdown tools sit right above the keyboard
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
                        Modifier.size(34.dp).clip(CircleShape).border(2.dp, if (live.label == 0) Color.White else Color(0xFF3A424C), CircleShape)
                            .clickable { edit { it.copy(label = 0) } }
                    )
                    LabelColors.forEachIndexed { i, c ->
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(c)
                                .then(if (live.label == i + 1) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)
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
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Chip)
                        .clickable { options = false; save(); Store.trash(id); onClose() }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Delete, null, tint = Danger)
                    Spacer(Modifier.width(12.dp))
                    Text("Move to trash", color = Danger, fontSize = 16.sp)
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}
