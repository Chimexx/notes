package app.notes

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Muted = Color(0xFFB8C0CC)
private val CardText = Color(0xFF3A424C)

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
        drawerContent = {
            ModalDrawerSheet {
                Text("Notes", fontSize = 26.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(24.dp, 40.dp, 24.dp, 16.dp))
                fun go(s: String) { section = s; scope.launch { drawer.close() } }
                NavigationDrawerItem(label = { Text("All notes") }, selected = section == "all", onClick = { go("all") },
                    modifier = Modifier.padding(horizontal = 12.dp))
                NavigationDrawerItem(label = { Text("Favorites") }, selected = section == "fav", onClick = { go("fav") },
                    modifier = Modifier.padding(horizontal = 12.dp))
                NavigationDrawerItem(label = { Text("Quick notes") }, selected = section == "quick", onClick = { go("quick") },
                    modifier = Modifier.padding(horizontal = 12.dp))
                HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 24.dp))
                Store.notebooks.forEach { nb ->
                    NavigationDrawerItem(label = { Text(nb.name) }, selected = section == "nb:${nb.id}",
                        onClick = { go("nb:${nb.id}") }, modifier = Modifier.padding(horizontal = 12.dp))
                }
                NavigationDrawerItem(label = { Text("New notebook", color = NotesBlue) }, selected = false,
                    onClick = { newNotebook = true }, modifier = Modifier.padding(horizontal = 12.dp))
                HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 24.dp))
                NavigationDrawerItem(label = { Text("Trash") }, selected = section == "trash", onClick = { go("trash") },
                    modifier = Modifier.padding(horizontal = 12.dp))
            }
        },
    ) {
        Box(Modifier.fillMaxSize().background(Screen)) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Filled.Menu, "Menu") }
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
                        TextButton(onClick = { searching = false; query = "" }) { Text("Cancel") }
                    } else {
                        Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        if (section == "trash" && notes.isNotEmpty()) {
                            TextButton(onClick = { Store.emptyTrash() }) { Text("Empty") }
                        }
                        IconButton(onClick = { searching = true }) { Icon(Icons.Filled.Search, "Search") }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.clip(RoundedCornerShape(50)).background(if (colorFilter == 0) NotesBlue else Color(0xFF232A33))
                        .clickable { colorFilter = 0 }.padding(horizontal = 14.dp, vertical = 6.dp)) { Text("All", fontSize = 13.sp) }
                    LabelColors.forEachIndexed { i, c ->
                        val sel = colorFilter == i + 1
                        Box(Modifier.size(28.dp).clip(CircleShape).background(c)
                            .then(if (sel) Modifier.border(BorderStroke(2.5.dp, Color.White), CircleShape) else Modifier)
                            .clickable { colorFilter = if (sel) 0 else i + 1 })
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
                    containerColor = NotesBlue, contentColor = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp),
                ) { Icon(Icons.Filled.Add, "New note") }
            }
        }
    }

    trashTarget?.let { n ->
        AlertDialog(
            onDismissRequest = { trashTarget = null },
            title = { Text(n.title.ifBlank { "Untitled" }) },
            text = { Text("Restore this note, or delete it for good?") },
            confirmButton = { TextButton(onClick = { Store.restore(n.id); trashTarget = null }) { Text("Restore") } },
            dismissButton = { TextButton(onClick = { Store.deleteForever(n.id); trashTarget = null }) { Text("Delete forever", color = Color(0xFFFF6B6B)) } },
        )
    }

    if (newNotebook) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newNotebook = false },
            title = { Text("New notebook") },
            text = {
                BasicTextField(value = name, onValueChange = { name = it }, singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 18.sp), cursorBrush = SolidColor(NotesBlue),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner -> if (name.isEmpty()) Text("Notebook name", color = Muted, fontSize = 18.sp); inner() })
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = { Store.addNotebook(name); newNotebook = false }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { newNotebook = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun NoteCard(n: Note, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(PaperColors[n.paper % PaperColors.size]).clickable(onClick = onClick).padding(14.dp)
    ) {
        if (n.title.isNotBlank()) {
            Text(n.title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
        }
        if (n.body.isNotBlank()) {
            Text(n.body, color = CardText, fontSize = 14.sp, maxLines = 7, overflow = TextOverflow.Ellipsis)
        }
        if (n.title.isBlank() && n.body.isBlank()) Text("Empty note", color = CardText, fontSize = 14.sp)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(n.updatedAt)), color = CardText, fontSize = 12.sp, modifier = Modifier.weight(1f))
            if (n.label > 0) Box(Modifier.size(10.dp).clip(CircleShape).background(LabelColors[n.label - 1]))
            if (n.favorite) Icon(Icons.Filled.Star, "Favorite", tint = Color(0xFFE8A200), modifier = Modifier.padding(start = 6.dp).size(16.dp))
        }
    }
}

@Composable
private fun Editor(id: String, onClose: () -> Unit) {
    val live = Store.get(id) ?: return
    var title by remember(id) { mutableStateOf(live.title) }
    var body by remember(id) { mutableStateOf(live.body) }
    var menu by remember { mutableStateOf(false) }
    val paper = PaperColors[live.paper % PaperColors.size]

    fun save() {
        val cur = Store.get(id) ?: return
        if (cur.title != title || cur.body != body) Store.update(cur.copy(title = title, body = body))
    }

    fun edit(f: (Note) -> Note) {
        val cur = Store.get(id) ?: return
        Store.update(f(cur.copy(title = title, body = body)))
    }

    LaunchedEffect(title, body) { delay(600); save() }
    DisposableEffect(id) {
        onDispose {
            if (Store.get(id) != null) {
                if (title.isBlank() && body.isBlank()) Store.deleteForever(id) else save()
            }
        }
    }

    Column(Modifier.fillMaxSize().background(paper).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Filled.ArrowBack, "Back", tint = Ink) }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { edit { it.copy(favorite = !it.favorite) } }) {
                Icon(Icons.Filled.Star, "Favorite", tint = if (live.favorite) Color(0xFFE8A200) else Ink.copy(alpha = 0.35f))
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More", tint = Ink) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.size(26.dp).clip(CircleShape).border(1.5.dp, Muted, CircleShape)
                            .clickable { edit { it.copy(label = 0) }; menu = false })
                        LabelColors.forEachIndexed { i, c ->
                            Box(Modifier.size(26.dp).clip(CircleShape).background(c)
                                .then(if (live.label == i + 1) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
                                .clickable { edit { it.copy(label = i + 1) }; menu = false })
                        }
                    }
                    HorizontalDivider()
                    if (live.notebookId != null) {
                        DropdownMenuItem(text = { Text("Remove from notebook") }, onClick = { edit { it.copy(notebookId = null) }; menu = false })
                    }
                    Store.notebooks.filter { it.id != live.notebookId }.forEach { nb ->
                        DropdownMenuItem(text = { Text("Move to ${nb.name}") }, onClick = { edit { it.copy(notebookId = nb.id) }; menu = false })
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Move to trash", color = Color(0xFFFF6B6B)) },
                        leadingIcon = { Icon(Icons.Filled.Delete, null, tint = Color(0xFFFF6B6B)) },
                        onClick = { menu = false; save(); Store.trash(id); onClose() },
                    )
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
            BasicTextField(
                value = title, onValueChange = { title = it },
                textStyle = TextStyle(color = Ink, fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
                cursorBrush = SolidColor(NotesBlue), modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner -> if (title.isEmpty()) Text("Title", color = Ink.copy(alpha = 0.4f), fontSize = 26.sp, fontWeight = FontWeight.SemiBold); inner() },
            )
            Spacer(Modifier.height(12.dp))
            BasicTextField(
                value = body, onValueChange = { body = it },
                textStyle = TextStyle(color = Ink, fontSize = 17.sp, lineHeight = 26.sp),
                cursorBrush = SolidColor(NotesBlue), modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 400.dp),
                decorationBox = { inner -> if (body.isEmpty()) Text("Start writing", color = Ink.copy(alpha = 0.4f), fontSize = 17.sp); inner() },
            )
        }
    }
}
