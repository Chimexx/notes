package app.notes

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

val CardInk = Color(0xFF1C2430)
val Gold = Color(0xFFE8A200)

fun inSection(n: Note, section: String): Boolean = when {
    section == "trash" -> n.trashedAt != null
    n.trashedAt != null -> false
    section == "fav" -> n.favorite
    section == "quick" -> n.quick
    section == "locked" -> Gate.isLocked(n)
    section == "attach" -> Store.attachments.any { it.noteId == n.id }
    section.startsWith("nb:") -> n.notebookId == section.removePrefix("nb:")
    else -> true
}

private sealed interface Entry {
    data class Heading(val text: String) : Entry
    data class Cards(val notes: List<Note>, val firstIndex: Int) : Entry
}

private fun monthTitle(ms: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    val now = Calendar.getInstance()
    val month = SimpleDateFormat("MMMM", Locale.getDefault()).format(Date(ms))
    return if (c.get(Calendar.YEAR) == now.get(Calendar.YEAR)) month else "$month ${c.get(Calendar.YEAR)}"
}

private fun buildEntries(notes: List<Note>): List<Entry> {
    val out = ArrayList<Entry>()
    var index = 0
    fun add(title: String, list: List<Note>) {
        if (list.isEmpty()) return
        out.add(Entry.Heading(title))
        list.chunked(3).forEach { out.add(Entry.Cards(it, index)); index += it.size }
    }
    add("Favorites", notes.filter { it.favorite })
    add("Quick notes", notes.filter { it.quick })
    notes.filter { !it.favorite && !it.quick }.groupBy { monthTitle(it.updatedAt) }.forEach { (m, l) -> add(m, l) }
    return out
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Home(onOpen: (String) -> Unit, onSearch: () -> Unit, onTrash: () -> Unit, onSettings: () -> Unit) {
    val pal = LocalPal.current
    var section by rememberSaveable { mutableStateOf("all") }
    var colorFilter by rememberSaveable { mutableStateOf(0) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var manage by remember { mutableStateOf(false) }
    var editNotebook by remember { mutableStateOf<Notebook?>(null) }
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var moving by remember { mutableStateOf(false) }
    fun endSelect() { selectMode = false; selected = emptySet() }
    fun toggle(id: String) { selected = if (id in selected) selected - id else selected + id }

    BackHandler(enabled = menu || selectMode || section != "all") {
        if (menu) menu = false else if (selectMode) endSelect() else section = "all"
    }

    val notes = Store.notes
        .filter { inSection(it, section) && (colorFilter == 0 || it.label == colorFilter) }
        .sortedByDescending { it.updatedAt }
    fun count(s: String) = Store.notes.count { inSection(it, s) }

    val heading = when {
        section == "fav" -> "Favorites"
        section == "quick" -> "Quick notes"
        section == "locked" -> "Locked notes"
        section == "attach" -> "Attachments"
        section.startsWith("nb:") -> Store.notebooks.firstOrNull { it.id == section.removePrefix("nb:") }?.name ?: "Notes"
        else -> "All notes"
    }
    val title = if (colorFilter != 0 && section == "all") listOf("Red", "Orange", "Yellow", "Green", "Blue", "Purple")[colorFilter - 1] + " notes" else heading

    val blurRadius by animateDpAsState(if (menu || manage || editNotebook != null) 18.dp else 0.dp, tween(240), label = "blur")
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val stamp = "$section/$colorFilter"
    val entries = buildEntries(notes)

    Box(Modifier.fillMaxSize().background(pal.screen)) {
        Box(Modifier.fillMaxSize().blur(blurRadius)) {
            LazyColumn(
                state = rememberLazyListState(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = top + 12.dp, bottom = bottom + 110.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    Column(Modifier.fillMaxWidth().padding(top = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(title, fontSize = 32.sp, lineHeight = 37.sp, fontWeight = FontWeight.SemiBold, color = pal.text, textAlign = TextAlign.Center)
                        Text("${notes.size} ${if (notes.size == 1) "note" else "notes"}", color = pal.muted, fontSize = 15.sp,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                }
                stickyHeader {
                    FilterPill(pal, colorFilter, onMenu = { menu = true }, onPick = { colorFilter = it })
                }
                if (entries.isEmpty()) {
                    item {
                        Text(
                            when (section) {
                                "locked", "attach" -> "Nothing here yet"
                                else -> "No notes here yet. Tap the pen to write one."
                            },
                            color = pal.muted, textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 80.dp),
                        )
                    }
                }
                items(entries) { e ->
                    when (e) {
                        is Entry.Heading -> Text(e.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = pal.text,
                            modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 10.dp))
                        is Entry.Cards -> Row(
                            Modifier.fillMaxWidth().padding(bottom = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            e.notes.forEachIndexed { i, n ->
                                Box(Modifier.weight(1f)) {
                                    NoteTile(
                                        n, pal, stamp, (e.firstIndex + i) * 25L,
                                        selectMode = selectMode, isSelected = n.id in selected,
                                        onLongClick = { selectMode = true; selected = selected + n.id },
                                    ) { if (selectMode) toggle(n.id) else onOpen(n.id) }
                                }
                            }
                            repeat(3 - e.notes.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }

            if (selectMode) {
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = bottom + 18.dp)
                        .fillMaxWidth().height(56.dp).glass(RoundedCornerShape(28.dp), pal).padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val closeSrc = remember { MutableInteractionSource() }
                    val closePressed by closeSrc.collectIsPressedAsState()
                    Box(
                        Modifier.size(44.dp).pressScale(closeSrc).clickable(interactionSource = closeSrc, indication = null) { endSelect() },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(G.Close, pal.text, 22.dp, closePressed) }
                    Text(
                        "${selected.size} selected", color = pal.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    val everything = notes.isNotEmpty() && selected.size == notes.size
                    SelectAction(G.Check, if (everything) "None" else "All", pal, enabled = notes.isNotEmpty()) {
                        selected = if (everything) emptySet() else notes.map { it.id }.toSet()
                    }
                    SelectAction(G.Book, "Move", pal, enabled = selected.isNotEmpty()) { moving = true }
                    SelectAction(G.Trash, "Delete", pal, enabled = selected.isNotEmpty(), danger = true) {
                        selected.forEach { Store.trash(it) }
                        endSelect()
                    }
                }
            } else {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = bottom + 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val searchSource = remember { MutableInteractionSource() }
                Row(
                    Modifier.weight(1f).height(56.dp).pressScale(searchSource).glass(RoundedCornerShape(28.dp), pal)
                        .clickable(interactionSource = searchSource, indication = null, onClick = onSearch)
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val pressed by searchSource.collectIsPressedAsState()
                    Glyph(G.Search, pal.text, 21.dp, pressed)
                    Text("Search notes and files", color = pal.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
                val penSource = remember { MutableInteractionSource() }
                val penPressed by penSource.collectIsPressedAsState()
                Box(
                    Modifier.size(56.dp).pressScale(penSource)
                        .glass(CircleShape, pal.copy(glassBorder = Color(0x2BFFFFFF), shadow = Color(0x57000000)), fill = Color(0xE0257DE0))
                        .clickable(interactionSource = penSource, indication = null) {
                            val nb = if (section.startsWith("nb:")) section.removePrefix("nb:") else null
                            onOpen(Store.create(nb, quick = section == "quick").id)
                        },
                    contentAlignment = Alignment.Center,
                ) { Glyph(G.Pen, Color.White, 25.dp, penPressed) }
            }
            }
        }

        // Side menu: blurred app behind, then the glass panel.
        OverlayLayer(blur = menu) {
        AnimatedVisibility(menu, enter = fadeIn(tween(180)), exit = fadeOut(tween(160))) {
            Box(
                Modifier.fillMaxSize().background(Color(0x1A000000))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { menu = false }
            )
        }
        AnimatedVisibility(
            menu,
            enter = slideInHorizontally(tween(240)) { -it } + fadeIn(tween(200)),
            exit = slideOutHorizontally(tween(200)) { -it } + fadeOut(tween(160)),
        ) {
            SideMenu(
                pal, section, ::count,
                onPick = { section = it; colorFilter = 0; menu = false },
                onTrash = { menu = false; onTrash() },
                onSettings = { menu = false; onSettings() },
                onManage = { menu = false; manage = true },
            )
        }

        }

        if (moving) MoveSheet(
            pal, onClose = { moving = false },
            onPick = { nb ->
                selected.forEach { id -> Store.get(id)?.let { Store.update(it.copy(notebookId = nb)) } }
                moving = false
                endSelect()
            },
        )
        if (manage) ManageNotebooks(pal, onClose = { manage = false }, onEdit = { manage = false; editNotebook = it })
        editNotebook?.let { nb ->
            EditNotebook(pal, nb, onClose = { editNotebook = null }, onDeleted = { if (section == "nb:${nb.id}") section = "all" })
        }
    }
}

// ---------- the sticky glass pill: menu button, All, six colour dots ----------

@Composable
private fun FilterPill(pal: Pal, filter: Int, onMenu: () -> Unit, onPick: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 6.dp)
            .glass(RoundedCornerShape(26.dp), pal)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBtn(G.Menu, pal.text, onClick = onMenu)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            val allSource = remember { MutableInteractionSource() }
            Box(
                Modifier.padding(end = 4.dp).pressScale(allSource).height(32.dp).clip(RoundedCornerShape(16.dp))
                    .border(1.5.dp, if (filter == 0) pal.accent else Color.Transparent, RoundedCornerShape(16.dp))
                    .clickable(interactionSource = allSource, indication = null) { onPick(0) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) { Text("All", color = pal.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            LabelColors.forEachIndexed { i, c ->
                val on = filter == i + 1
                val src = remember { MutableInteractionSource() }
                Box(
                    Modifier.size(width = 38.dp, height = 44.dp).pressScale(src)
                        .clickable(interactionSource = src, indication = null) { onPick(if (on) 0 else i + 1) },
                    contentAlignment = Alignment.Center,
                ) {
                    // Selected: a 3 dp gap in the screen colour, then a 2 dp ring in the text colour.
                    Box(
                        Modifier.size(20.dp).drawBehind {
                            if (on) {
                                drawCircle(pal.text, radius = size.minDimension / 2 + 5.dp.toPx())
                                drawCircle(pal.screen, radius = size.minDimension / 2 + 3.dp.toPx())
                            }
                        }.clip(CircleShape).background(c)
                    )
                }
            }
        }
    }
}

// ---------- paper tile ----------

private class FoldShape(val fold: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        density: androidx.compose.ui.unit.Density,
    ): androidx.compose.ui.graphics.Outline {
        val f = fold.coerceAtMost(size.width)
        val p = Path().apply {
            val r = minOf(5f * density.density, f / 3f)
            val k = r / 1.41421f
            moveTo(0f, 0f); lineTo(size.width - f - r, 0f)
            quadraticTo(size.width - f, 0f, size.width - f + k, k)
            lineTo(size.width - k, f - k)
            quadraticTo(size.width, f, size.width, f + r)
            lineTo(size.width, size.height); lineTo(0f, size.height); close()
        }
        return androidx.compose.ui.graphics.Outline.Generic(p)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteTile(
    n: Note, pal: Pal, stamp: String, delayMs: Long,
    selectMode: Boolean = false, isSelected: Boolean = false, onLongClick: () -> Unit = {},
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val density = LocalDensity.current
    val fold by animateFloatAsState(if (pressed) 24f else 17f, tween(220), label = "fold")
    val foldPx = with(density) { fold.dp.toPx() }
    val dens = density.density
    val hasFold = n.label > 0
    val locked = Gate.isLocked(n)

    // Entrance: rise 8 dp, scale up from 97%, fade in from 50%, staggered by position.
    var shown by remember(stamp, n.id) { mutableStateOf(false) }
    LaunchedEffect(stamp, n.id) { delay(delayMs.coerceAtMost(400)); shown = true }
    val a by animateFloatAsState(if (shown) 1f else 0.5f, tween(280), label = "a")
    val s by animateFloatAsState(if (shown) 1f else 0.97f, tween(280), label = "s")
    val ty by animateFloatAsState(if (shown) 0f else 8f, tween(280), label = "ty")

    val paper = if (locked) pal.lockedPaper else PaperColors[n.paper % PaperColors.size]
    val foldColor = if (hasFold) LabelColors[n.label - 1] else Color.Transparent
    val dateText = SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(n.updatedAt))

    Column(
        Modifier.fillMaxWidth().pressScale(source)
            .graphicsLayer { alpha = a; scaleX = s; scaleY = s; translationY = with(density) { ty.dp.toPx() } }
            .combinedClickable(interactionSource = source, indication = null, onClick = onClick, onLongClick = onLongClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(100.dp)) {
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier.fillMaxSize().clip(shape).then(if (hasFold) Modifier.clip(FoldShape(foldPx)) else Modifier).background(paper),
            ) {
                if (!locked) {
                    Text(
                        plainPreview(n.body),
                        color = CardInk, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 5, overflow = TextOverflow.Clip,
                        modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = if (hasFold) 30.dp else 10.dp),
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Glyph(G.Lock, CardInk, 30.dp, pressed) }
                }
            }
            if (selectMode) {
                Box(
                    Modifier.padding(8.dp).size(24.dp).clip(CircleShape)
                        .background(if (isSelected) NotesBlue else Color(0x66FFFFFF))
                        .border(2.dp, if (isSelected) NotesBlue else Color(0xFF8A94A3), CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (isSelected) Glyph(G.Check, Color.White, 16.dp) }
            }
            if (hasFold) {
                Box(
                    Modifier.fillMaxSize().drawBehind {
                        val p = Path().apply {
                            val r = minOf(5f * dens, foldPx / 3f)
                            val k = r / 1.41421f
                            moveTo(size.width - foldPx + k, k)
                            lineTo(size.width - k, foldPx - k)
                            quadraticTo(size.width, foldPx, size.width - r, foldPx)
                            lineTo(size.width - foldPx + r, foldPx)
                            quadraticTo(size.width - foldPx, foldPx, size.width - foldPx, foldPx - r)
                            lineTo(size.width - foldPx, r)
                            quadraticTo(size.width - foldPx, 0f, size.width - foldPx + k, k)
                            close()
                        }
                        drawPath(p, foldColor)
                    }
                )
            }
        }
        Text(
            n.title.ifBlank { "Untitled" }, color = pal.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(dateText, color = pal.muted, fontSize = 12.sp)
            if (n.favorite) Glyph(G.Star, Gold, 13.dp, pressed, filled = true)
        }
    }
}

// ---------- the side menu ----------

@Composable
private fun MenuRow(icon: G, label: String, count: Int, selected: Boolean, pal: Pal, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        Modifier.fillMaxWidth().height(50.dp).pressScale(source).clip(RoundedCornerShape(12.dp))
            .background(if (selected) pal.selected else Color.Transparent)
            .clickable(interactionSource = source, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Glyph(icon, pal.text, 21.dp, pressed)
        Text(label, fontSize = 16.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = pal.text,
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$count", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = pal.count)
    }
}

@Composable
private fun SideMenu(
    pal: Pal, section: String, count: (String) -> Int,
    onPick: (String) -> Unit, onTrash: () -> Unit, onSettings: () -> Unit, onManage: () -> Unit,
) {
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize().padding(start = 10.dp, top = top + 10.dp, bottom = bottom + 24.dp)) {
        Column(
            Modifier.width(318.dp).fillMaxHeight().glass(RoundedCornerShape(30.dp), pal, fill = pal.glassMenu)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(12.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 14.dp).padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Notes", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.weight(1f))
                IconBtn(G.Gear, pal.text, onClick = onSettings)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                MenuRow(G.Note, "All notes", count("all"), section == "all", pal) { onPick("all") }
                MenuRow(G.Star, "Favorites", count("fav"), section == "fav", pal) { onPick("fav") }
                MenuRow(G.Bolt, "Quick notes", count("quick"), section == "quick", pal) { onPick("quick") }
                MenuRow(G.Lock, "Locked notes", count("locked"), section == "locked", pal) { onPick("locked") }
                MenuRow(G.Clip, "Attachments", count("attach"), section == "attach", pal) { onPick("attach") }
                MenuRow(G.Trash, "Trash", count("trash"), false, pal) { onTrash() }
                Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth().height(1.dp).background(pal.divider))
                Store.notebooks.forEach { nb ->
                    MenuRow(G.Book, nb.name, count("nb:${nb.id}"), section == "nb:${nb.id}", pal) { onPick("nb:${nb.id}") }
                }
                val src = remember { MutableInteractionSource() }
                Box(
                    Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp).fillMaxWidth().height(44.dp).pressScale(src)
                        .clip(RoundedCornerShape(22.dp)).background(pal.btnSoft)
                        .clickable(interactionSource = src, indication = null, onClick = onManage),
                    contentAlignment = Alignment.Center,
                ) { Text("Manage notebooks", color = pal.text, fontWeight = FontWeight.SemiBold) }
            }
            val sync = remember { MutableInteractionSource() }
            val syncPressed by sync.collectIsPressedAsState()
            Row(
                Modifier.fillMaxWidth().clickable(interactionSource = sync, indication = null, onClick = onSettings)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Glyph(G.Sync, pal.count, 18.dp, syncPressed)
                Text(
                    if (!Sync.signedIn) "Not signed in" else if (Sync.syncing) "Syncing\u2026" else Sync.status,
                    color = pal.count, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SelectAction(g: G, label: String, pal: Pal, enabled: Boolean, danger: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val tint = if (!enabled) pal.muted else if (danger) pal.danger else pal.text
    Row(
        Modifier.height(44.dp).pressScale(src).clip(RoundedCornerShape(22.dp))
            .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Glyph(g, tint, 20.dp, pressed)
        Text(label, color = tint, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
