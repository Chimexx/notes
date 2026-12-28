@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.notes

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import android.content.Intent
import kotlin.math.abs
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.lerp
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.togetherWith
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.Dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.compositeOver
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
    // All notes lists the folders, then only the notes that are in no folder (quick notes included).
    section == "all" -> n.notebookId == null
    else -> true
}

private sealed interface Entry {
    data class Heading(val text: String) : Entry
    data class Cards(val notes: List<Note>, val firstIndex: Int) : Entry
}

private fun monthTitle(ms: Long): String {
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    val now = Calendar.getInstance()
    val month = Dates.format("LLLL", ms)
    return if (c.get(Calendar.YEAR) == now.get(Calendar.YEAR)) month else "$month ${c.get(Calendar.YEAR)}"
}

private fun letterTitle(n: Note): String {
    val c = n.title.trim().firstOrNull { it.isLetterOrDigit() } ?: return "#"
    return if (c.isDigit()) "#" else c.uppercaseChar().toString()
}

private fun buildEntries(notes: List<Note>, sort: NoteSort, columns: Int): List<Entry> {
    val out = ArrayList<Entry>()
    var index = 0
    fun add(title: String, list: List<Note>) {
        if (list.isEmpty()) return
        out.add(Entry.Heading(title))
        list.chunked(columns).forEach { out.add(Entry.Cards(it, index)); index += it.size }
    }
    add("Favorites", notes.filter { it.favorite })
    add("Quick notes", notes.filter { it.quick })
    notes.filter { !it.favorite && !it.quick }.groupBy { if (sort.byTitle) letterTitle(it) else monthTitle(sort.key(it)) }.forEach { (m, l) -> add(m, l) }
    return out
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Home(onOpen: (String) -> Unit, onSearch: () -> Unit, onTrash: () -> Unit, onSettings: () -> Unit, onReminders: () -> Unit = {}) {
    val pal = LocalPal.current
    var section by rememberSaveable { mutableStateOf("all") }
    var colorFilter by rememberSaveable { mutableStateOf(0) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var manage by remember { mutableStateOf(false) }
    var editNotebook by remember { mutableStateOf<Notebook?>(null) }
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var moving by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var showSort by remember { mutableStateOf(false) }
    var showHomeMore by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var colorsOpen by rememberSaveable { mutableStateOf(false) }
    var dragNote by remember { mutableStateOf<String?>(null) }
    var dragFolder by remember { mutableStateOf<String?>(null) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    val folderRects = remember { mutableStateMapOf<String, Rect>() }
    var mergeAsk by remember { mutableStateOf<Pair<String, String>?>(null) }
    var selectedFolders by remember { mutableStateOf(setOf<String>()) }
    var mergePick by remember { mutableStateOf(false) }
    var deleteFolders by remember { mutableStateOf(false) }
    var folderMenu by remember { mutableStateOf<Notebook?>(null) }
    var deleteOne by remember { mutableStateOf<Notebook?>(null) }
    fun folderAt(): String? = folderRects.entries.firstOrNull { it.value.contains(dragPos) }?.key
    // Drag effects. dragPos is only read while drawing (ghost offset) and through hoverFolder,
    // so moving the finger never recomposes the list: the ghost glides without frame drops.
    val hoverFolder by remember { derivedStateOf { if (dragNote != null || dragFolder != null) folderAt() else null } }
    var dragIds by remember { mutableStateOf(setOf<String>()) }
    var dragStart by remember { mutableStateOf(Offset.Zero) }
    var flying by remember { mutableStateOf(false) }
    var flyHit by remember { mutableStateOf(false) }
    var flyFrom by remember { mutableStateOf(Offset.Zero) }
    var flyTo by remember { mutableStateOf(Offset.Zero) }
    val lift = remember { Animatable(0f) }
    val fly = remember { Animatable(0f) }
    var moveAsk by remember { mutableStateOf<Notebook?>(null) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var confirmDelete by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun beginDrag(p: Offset) {
        dragPos = p; dragStart = p
        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
        scope.launch { fly.snapTo(0f); lift.snapTo(0f); lift.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 500f)) }
    }
    /** Lets go of the ghost: it sinks into [target] and then [apply] runs, or it drifts back and fades on a miss. */
    fun endDrag(target: String?, apply: () -> Unit) {
        val to = target?.let { folderRects[it]?.center }
        flyFrom = dragPos; flyTo = to ?: dragStart; flyHit = to != null; flying = true
        scope.launch {
            fly.animateTo(1f, tween(if (to != null) 280 else 240, easing = FastOutSlowInEasing))
            if (to != null) apply()
            dragNote = null; dragFolder = null; dragIds = emptySet(); flying = false
            fly.snapTo(0f); lift.snapTo(0f)
        }
    }
    val exporter = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { tree ->
        if (tree != null) {
            val picked = selected.mapNotNull { Store.get(it) }
            note = "Exporting…"
            scope.launch { note = MdFiles.export(ctx, tree, picked).exported() }
            selectMode = false; selected = emptySet()
        }
    }
    fun endSelect() { selectMode = false; selected = emptySet(); selectedFolders = emptySet(); showMore = false }
    fun picked() = selected.mapNotNull { Store.get(it) }
    fun lockSelected() {
        val list = picked()
        if (list.isEmpty()) return
        if (list.all { it.locked }) Gate.require("Remove the lock") { list.forEach { Store.update(it.copy(locked = false)) }; note = "Unlocked"; endSelect() }
        else if (Gate.available()) { list.forEach { Store.update(it.copy(locked = true)) }; note = "Locked"; endSelect() }
        else note = "Set a phone lock first"
    }
    fun shareSelected() {
        val list = picked()
        if (list.isEmpty()) return
        val go = {
            scope.launch {
                val text = list.joinToString("\n\n") { MdFiles.textOf(it) }
                val files = Attach.sharable(ctx, list.flatMap { Store.attachmentsOf(it.id) })
                val send = when (files.size) {
                    0 -> Intent(Intent.ACTION_SEND).setType("text/plain")
                    1 -> Intent(Intent.ACTION_SEND).setType(ctx.contentResolver.getType(files[0]) ?: "*/*").putExtra(Intent.EXTRA_STREAM, files[0])
                    else -> Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files))
                }.putExtra(Intent.EXTRA_TEXT, text).putExtra(Intent.EXTRA_SUBJECT, if (list.size == 1) list[0].title else "${list.size} notes")
                if (files.isNotEmpty()) {
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    send.clipData = android.content.ClipData.newRawUri("", files[0]).also { c -> files.drop(1).forEach { c.addItem(android.content.ClipData.Item(it)) } }
                }
                ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
        if (list.any { Gate.isLocked(it) }) Gate.require("Share locked notes") { go() } else go()
    }
    fun toggle(id: String) { selected = if (id in selected) selected - id else selected + id }

    BackHandler(enabled = menu || selectMode || searching || section != "all") {
        if (menu) menu = false else if (selectMode) endSelect() else if (searching) { searching = false; query = "" } else section = "all"
    }

    val q = query.trim()
    val notes = (if (searching && q.isNotEmpty()) {
        // Search looks through every note (not Trash): titles, tags, text of unlocked notes, and words found in their files.
        Store.notes.filter { n ->
            n.trashedAt == null && (n.title.contains(q, true) || n.tags.contains(q, true) ||
                (!Gate.isLocked(n) && (n.body.contains(q, true) || Store.attachments.any { it.noteId == n.id && (it.ocr.contains(q, true) || it.name.contains(q, true)) })))
        }
    } else Store.notes
        // A colour filter on All notes looks inside folders too.
        .filter { inSection(it, if (section == "all" && colorFilter != 0) "any" else section) && (colorFilter == 0 || it.label == colorFilter) })
        .let { SortState.mode.sort(it) }
    fun count(s: String) = Store.notes.count { inSection(it, s) }

    val heading = when {
        section == "fav" -> "Favorites"
        section == "quick" -> "Quick notes"
        section == "locked" -> "Locked notes"
        section == "attach" -> "Attachments"
        section.startsWith("nb:") -> Store.notebooks.firstOrNull { it.id == section.removePrefix("nb:") }?.name ?: "Notes"
        else -> "All notes"
    }
    val title = if (searching) "Search" else if (colorFilter != 0 && section == "all") listOf("Red", "Orange", "Yellow", "Green", "Blue", "Purple")[colorFilter - 1] + " notes" else heading

    val listState = rememberLazyListState()
    val haze = remember { HazeState() }
    val blurRadius by animateDpAsState(if (menu || manage || editNotebook != null) 10.dp else 0.dp, tween(240), label = "blur")
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // The top bar scrolls with the list until it reaches the status bar, then a pinned copy takes over.
    val pinAt = with(LocalDensity.current) { (top - 6.dp).toPx() }
    // Where the bar's slot in the list is on screen right now (null when it has scrolled far away).
    fun slotY(): Float? {
        val info = listState.layoutInfo
        val pill = info.visibleItemsInfo.firstOrNull { it.index == 1 } ?: return if (listState.firstVisibleItemIndex > 1) Float.NEGATIVE_INFINITY else null
        return (pill.offset - info.viewportStartOffset).toFloat()
    }
    val stuck by remember(pinAt) { androidx.compose.runtime.derivedStateOf { (slotY() ?: Float.MAX_VALUE) <= pinAt } }
    var barHeight by remember { mutableStateOf(0) }
    val stamp = "$section/$colorFilter"
    val view = SortState.view
    val entries = buildEntries(notes, SortState.mode, view.columns)

    Box(Modifier.fillMaxSize().background(pal.screen)) {
        Box(Modifier.fillMaxSize().blur(blurRadius)) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = top + 12.dp, bottom = bottom + 110.dp),
                // One blur source: the whole list. The bars float above it and blur what scrolls beneath.
                modifier = Modifier.fillMaxSize().haze(haze),
            ) {
                item {
                    // Both headings share one height, so entering select mode does not shift the notes.
                    // One UI: a tall, calm title area (about a third of the screen) that scrolls away.
                    val headH = maxOf(200.dp, (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.30f).dp - top)
                    androidx.compose.animation.Crossfade(selectMode, Modifier.fillMaxWidth().height(headH), animationSpec = tween(180), label = "head") { picking ->
                    if (picking) Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(if (selected.isEmpty() && selectedFolders.isEmpty()) "Select notes" else if (selected.isEmpty()) "${selectedFolders.size} ${if (selectedFolders.size == 1) "folder" else "folders"} selected" else "${selected.size + selectedFolders.size} selected", fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, color = pal.text)
                        val everything = notes.isNotEmpty() && selected.size == notes.size
                        Row(
                            Modifier.padding(top = 10.dp).clip(RoundedCornerShape(18.dp))
                                .clickable { selected = if (everything) emptySet() else notes.map { it.id }.toSet() }.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Radio(everything, 22.dp)
                            Text("All", color = pal.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        }
                    } else Box(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(title, fontSize = 32.sp, lineHeight = 37.sp, fontWeight = FontWeight.SemiBold, color = pal.text, textAlign = TextAlign.Center)
                        val nbs = Store.notebooks.size
                        val sub = (if (section == "all" && colorFilter == 0) "$nbs ${if (nbs == 1) "folder" else "folders"} · " else "") +
                            "${notes.size} ${if (notes.size == 1) "note" else "notes"}"
                        Text(sub, color = pal.muted, fontSize = 15.sp,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                    }
                    }
                }
                // The bar itself floats above the list (below); this keeps its place in the list.
                item { Spacer(Modifier.fillMaxWidth().height(with(LocalDensity.current) { barHeight.toDp() })) }
                if (section == "all" && colorFilter == 0 && !searching && Store.notebooks.isNotEmpty()) item {
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val folderW = (maxWidth - 30.dp) / 4
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
                    ) {
                        Store.notebooks.forEach { nb ->
                            FolderCard(
                                nb, count("nb:${nb.id}"), width = folderW,
                                selectMode = selectMode, isSelected = nb.id in selectedFolders,
                                onHold = {
                                    // With notes picked, holding a folder offers to move them there; otherwise it marks the folder.
                                    if (selected.isNotEmpty()) {
                                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                        moveAsk = nb
                                    } else { selectMode = true; if (nb.id !in selectedFolders) selectedFolders = selectedFolders + nb.id }
                                },
                                highlight = hoverFolder == nb.id && (dragNote != null || (dragFolder != null && dragFolder != nb.id)),
                                ghost = dragFolder == nb.id,
                                onBounds = { folderRects[nb.id] = it },
                                onDragStart = { p ->
                                    if (selected.isEmpty() && moveAsk == null && dragNote == null && !flying) { dragFolder = nb.id; beginDrag(p) }
                                },
                                onDrag = { p -> if (dragFolder == nb.id && !flying) dragPos = p },
                                onDragEnd = {
                                    if (dragFolder == nb.id && !flying) {
                                        val t = folderAt()?.takeIf { it != nb.id }
                                        endDrag(t) { mergeAsk = nb.id to t!! }
                                    }
                                },
                            ) {
                                if (selectMode) {
                                    selectedFolders = if (nb.id in selectedFolders) selectedFolders - nb.id else selectedFolders + nb.id
                                } else section = "nb:${nb.id}"
                            }
                        }
                    }
                    }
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
                            modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 10.dp))
                        is Entry.Cards -> Row(
                            Modifier.fillMaxWidth().padding(bottom = when (view) { ViewMode.SimpleList -> 10.dp; ViewMode.List -> 18.dp; else -> 14.dp }),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            e.notes.forEachIndexed { i, n ->
                                Box(Modifier.weight(1f)) {
                                    NoteTile(
                                        n, pal, stamp, (e.firstIndex + i) * 25L, view = view,
                                        selectMode = selectMode, isSelected = n.id in selected,
                                        dragging = n.id in dragIds,
                                        onHold = { selectMode = true; if (n.id !in selected) selected = selected + n.id },
                                        onDragStart = { p ->
                                            if (dragNote == null && dragFolder == null && !flying) {
                                                // Every picked note travels together, led by the one under the finger.
                                                dragIds = selected + n.id; dragNote = n.id; beginDrag(p)
                                            }
                                        },
                                        onDrag = { p -> if (dragNote == n.id && !flying) dragPos = p },
                                        onDragEnd = {
                                            if (dragNote == n.id && !flying) {
                                                val t = folderAt()
                                                val ids = dragIds
                                                endDrag(t) {
                                                    ids.forEach { id -> Store.get(id)?.let { Store.update(it.copy(notebookId = t)) } }
                                                    note = "Moved to ${Store.notebooks.firstOrNull { it.id == t }?.name ?: "folder"}"
                                                    endSelect()
                                                }
                                            }
                                        },
                                    ) { if (selectMode) toggle(n.id) else onOpen(n.id) }
                                }
                            }
                            repeat(view.columns - e.notes.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }

            Box(
                Modifier.align(Alignment.TopStart).fillMaxWidth()
                    .offset { IntOffset(0, maxOf(pinAt, slotY() ?: 100000f).toInt()) }
                    .padding(horizontal = 14.dp)
                    .onSizeChanged { barHeight = it.height },
            ) {
                TopBar(haze = haze, showTitle = stuck, pal, title, searching = searching, query = query, onQuery = { query = it },
                    onSearch = { searching = true }, onCloseSearch = { searching = false; query = "" },
                    onMenu = { menu = true }, onSort = { showSort = true }, onMore = { showHomeMore = true },
                    colorsOpen = colorsOpen || colorFilter != 0, colorFilter = colorFilter, onPick = { colorFilter = it },
                    onCloseColors = { colorsOpen = false; colorFilter = 0 })
            }
            AnimatedVisibility(
                selectMode, Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(180)) + androidx.compose.animation.slideInVertically(tween(220)) { it / 3 },
                exit = fadeOut(tween(140)) + androidx.compose.animation.slideOutVertically(tween(180)) { it / 3 },
            ) {
                val has = selected.isNotEmpty()
                val allLocked = has && picked().all { it.locked }
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = bottom + 16.dp)
                        .fillMaxWidth().height(56.dp).frosted(RoundedCornerShape(28.dp), pal, haze).padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!has && selectedFolders.isNotEmpty()) {
                        BarAction(G.Folder, "Merge", pal, selectedFolders.size > 1) { mergePick = true }
                        BarAction(G.Trash, "Delete", pal, true, danger = true) { deleteFolders = true }
                    } else {
                    BarAction(G.Folder, "Move", pal, has) { moving = true }
                    BarAction(G.Lock, if (allLocked) "Unlock" else "Lock", pal, has) { lockSelected() }
                    BarAction(G.Share, "Share", pal, has) { shareSelected() }
                    BarAction(G.Trash, "Delete", pal, has, danger = true) { confirmDelete = true }
                    BarAction(G.More, "More", pal, has) { showMore = true }
                    }
                }
            }
            AnimatedVisibility(
                !selectMode, Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(180)) + androidx.compose.animation.slideInVertically(tween(220)) { it / 3 },
                exit = fadeOut(tween(140)) + androidx.compose.animation.slideOutVertically(tween(180)) { it / 3 },
            ) {
            Row(
                Modifier.padding(start = 14.dp, end = 14.dp, bottom = bottom + 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Spacer(Modifier.weight(1f))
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
                onReminders = { menu = false; onReminders() },
                onFolderHold = { folderMenu = it },
            )
        }

        }

        OverlayLayer(blur = showHomeMore, soft = true) {
            Box(Modifier.fillMaxSize()) {
                AnimatedVisibility(showHomeMore, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
                    Box(Modifier.fillMaxSize().background(Color(0x1A000000))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showHomeMore = false })
                }
                AnimatedVisibility(
                    showHomeMore,
                    // Opens just under the top bar, wherever the bar is.
                    modifier = Modifier.align(Alignment.TopEnd).offset { IntOffset(0, (maxOf(pinAt, slotY() ?: pinAt) + barHeight).toInt()) }.padding(end = 14.dp),
                    enter = fadeIn(tween(180)) + androidx.compose.animation.scaleIn(tween(200), initialScale = 0.9f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f)),
                    exit = fadeOut(tween(140)),
                ) {
                    PopupCard(pal, min = 250.dp, maxHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.72f).dp, padding = PaddingValues(horizontal = 22.dp, vertical = 10.dp)) {
                        @Composable fun group(name: String) =
                            Text(name, color = pal.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                        @Composable fun divider() = Box(Modifier.padding(vertical = 6.dp).fillMaxWidth().height(1.dp).background(pal.muted.copy(alpha = 0.18f)))
                        group("View")
                        ViewMode.values().forEach { v ->
                            val src = remember { MutableInteractionSource() }
                            Row(
                                Modifier.fillMaxWidth().height(46.dp).pressScale(src, 0.97f)
                                    .clickable(interactionSource = src, indication = null) { SortState.chooseView(v); showHomeMore = false },
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                val on = SortState.view == v
                                Glyph(v.glyph, if (on) NotesBlue else pal.text, 20.dp, false)
                                Text(v.label, fontSize = 17.sp, color = if (on) NotesBlue else pal.text, modifier = Modifier.weight(1f))
                                if (on) Glyph(G.Tick, NotesBlue, 18.dp, false)
                            }
                        }
                        divider()
                        group("Notes")
                        MoreItem("Select notes", pal) { showHomeMore = false; selectMode = true }
                        MoreItem(if (colorsOpen || colorFilter != 0) "Hide colour filter" else "Filter by colour", pal) {
                            showHomeMore = false
                            if (colorsOpen || colorFilter != 0) { colorsOpen = false; colorFilter = 0 } else colorsOpen = true
                        }
                        divider()
                        group("Folders")
                        MoreItem("New folder", pal) { showHomeMore = false; editNotebook = Notebook("", "") }
                        MoreItem("Manage folders", pal) { showHomeMore = false; manage = true }
                    }
                }
            }
        }
        OverlayLayer(blur = showMore, soft = true) {
            Box(Modifier.fillMaxSize()) {
                AnimatedVisibility(showMore, enter = fadeIn(tween(160)), exit = fadeOut(tween(140))) {
                    Box(Modifier.fillMaxSize().background(Color(0x1A000000))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { showMore = false })
                }
                AnimatedVisibility(
                    showMore, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = bottom + 84.dp),
                    enter = fadeIn(tween(180)) + androidx.compose.animation.scaleIn(tween(200), initialScale = 0.9f, transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 1f)),
                    exit = fadeOut(tween(140)),
                ) {
                    PopupCard(pal, min = 250.dp, maxHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.72f).dp, padding = PaddingValues(horizontal = 22.dp, vertical = 10.dp)) {
                        val list = picked()
                        val allFav = list.isNotEmpty() && list.all { it.favorite }
                        MoreItem("Duplicate note", pal) {
                            list.forEach { n -> val c = Store.create(n.notebookId); Store.update(c.copy(title = n.title.ifBlank { "Untitled" } + " (copy)", body = n.body, label = n.label, paper = n.paper, tags = n.tags)); Store.lend(n.id, c.id) }
                            note = "Duplicated"; endSelect()
                        }
                        MoreItem(if (allFav) "Remove from favorites" else "Add to favorites", pal) {
                            list.forEach { Store.update(it.copy(favorite = !allFav)) }; endSelect()
                        }
                        MoreItem("Export as Markdown", pal) {
                            showMore = false
                            // Exported files are not locked, so locked notes ask first.
                            if (picked().any { Gate.isLocked(it) }) Gate.require("Export locked notes") { exporter.launch(null) } else exporter.launch(null)
                        }
                        MoreItem("Details", pal) { showMore = false; details = true }
                    }
                }
            }
        }
        if (confirmDelete) GlassSheet(pal, onDismiss = { confirmDelete = false }) {
            val n = selected.size
            SheetTitle("Move ${if (n == 1) "this note" else "$n notes"} to Trash?", pal)
            Text("You can bring ${if (n == 1) "it" else "them"} back from Trash.", color = pal.muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostPill("Cancel", pal) { confirmDelete = false }
                Box(
                    Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xFFCF4141))
                        .clickable { confirmDelete = false; selected.forEach { Store.trash(it) }; endSelect() }.padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Delete", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
            }
        }
        if (details) GlassSheet(pal, onDismiss = { details = false }) {
            val list = picked()
            SheetTitle("Details", pal)
            if (list.size == 1) {
                val n = list[0]
                val nb = Store.notebooks.firstOrNull { it.id == n.notebookId }?.name ?: "No folder"
                listOf("Title" to n.title.ifBlank { "Untitled" }, "Folder" to nb, "Created" to Dates.full(n.createdAt),
                    "Changed" to Dates.full(n.updatedAt), "Words" to "${n.body.split(Regex("\\s+")).count { it.isNotBlank() }}",
                    "Files" to "${Store.attachmentsOf(n.id).size}").forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(k, color = pal.muted, fontSize = 15.sp, modifier = Modifier.width(100.dp))
                        Text(v, color = pal.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    }
                }
            } else {
                Text("${list.size} notes, ${list.sumOf { it.body.split(Regex("\\s+")).count { w -> w.isNotBlank() } }} words", color = pal.text, fontSize = 16.sp)
            }
            Box(Modifier.height(12.dp))
            PrimaryPill("Done", { details = false })
        }
        LaunchedEffect(note) { if (note.isNotEmpty()) { delay(2200); note = "" } }
        AnimatedVisibility(
            note.isNotEmpty(), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottom + 90.dp),
            enter = fadeIn(tween(180)), exit = fadeOut(tween(160)),
        ) {
            Text(note, color = pal.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 14.dp).frosted(RoundedCornerShape(24.dp), pal, haze, fill = pal.glassMenu).padding(horizontal = 20.dp, vertical = 14.dp))
        }

        if (dragNote != null || dragFolder != null) {
            val folderGhost = dragFolder?.let { id -> Store.notebooks.firstOrNull { it.id == id } }
            val leadPaper = dragNote?.let { Store.get(it)?.paper } ?: 0
            val papers = listOf(leadPaper) + dragIds.filter { it != dragNote }.mapNotNull { Store.get(it)?.paper }
            Box(
                Modifier
                    .offset {
                        val p = if (flying) lerp(flyFrom, flyTo, fly.value) else dragPos
                        IntOffset((p.x - 48.dp.toPx()).toInt(), (p.y - 56.dp.toPx()).toInt())
                    }
                    .graphicsLayer {
                        val f = if (flying) fly.value else 0f
                        val l = lift.value
                        val sc = (0.9f + 0.12f * l) * (if (flyHit) 1f - 0.72f * f else 1f - 0.1f * f)
                        scaleX = sc; scaleY = sc
                        alpha = (l.coerceIn(0f, 1f)) * (1f - f)
                        rotationZ = 3f * l * (1f - f)
                    }
            ) {
                if (folderGhost != null) Box(Modifier.padding(8.dp).shadow(10.dp, RoundedCornerShape(12.dp))) { FolderCard(folderGhost, count("nb:${folderGhost.id}")) }
                else NoteDragGhost(papers, dragIds.size)
            }
        }
        mergeAsk?.let { (from, to) ->
            val a = Store.notebooks.firstOrNull { it.id == from }?.name ?: ""
            val b = Store.notebooks.firstOrNull { it.id == to }?.name ?: ""
            GlassSheet(pal, onDismiss = { mergeAsk = null }) {
                SheetTitle("Merge $a into $b?", pal)
                Text("Every note in $a moves to $b, and $a is deleted.", color = pal.muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostPill("Cancel", pal) { mergeAsk = null }
                    PrimaryPill("Merge", { Store.mergeNotebook(from, to); if (section == "nb:$from") section = "all"; mergeAsk = null; note = "Merged into $b" })
                }
            }
        }
        moveAsk?.let { nb ->
            val n = selected.size
            val word = if (n == 1) "note" else "notes"
            GlassSheet(pal, onDismiss = { moveAsk = null }) {
                SheetTitle("Move to ${nb.name}?", pal)
                Text("The $n selected $word will go into this folder.", color = pal.muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostPill("Cancel", pal) { moveAsk = null }
                    PrimaryPill("Move $n $word", {
                        selected.forEach { id -> Store.get(id)?.let { Store.update(it.copy(notebookId = nb.id)) } }
                        note = "Moved to ${nb.name}"; moveAsk = null; endSelect()
                    })
                }
            }
        }
        if (mergePick) GlassSheet(pal, onDismiss = { mergePick = false }) {
            SheetTitle("Merge into", pal)
            Text("Every note in the other selected folders moves here, and those folders are deleted.", color = pal.muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 10.dp))
            Store.notebooks.filter { it.id in selectedFolders }.forEach { target ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                        val others = Store.notebooks.filter { it.id in selectedFolders && it.id != target.id }
                        val go = {
                            others.forEach { Store.mergeNotebook(it.id, target.id); if (section == "nb:${it.id}") section = "all" }
                            note = "Merged into ${target.name}"; mergePick = false; endSelect()
                        }
                        if (others.any { it.locked } || target.locked) Gate.require("Merge locked folders") { go() } else go()
                    }.padding(horizontal = 6.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Glyph(G.Folder, folderColor(target), 21.dp)
                    Text(target.name, color = pal.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        if (deleteFolders) {
            val n = selectedFolders.size
            ConfirmSheet(pal, "Delete $n ${if (n == 1) "folder" else "folders"}?", "Their notes stay in All notes, outside any folder.", "Delete",
                onConfirm = {
                    val list = Store.notebooks.filter { it.id in selectedFolders }
                    val go = {
                        list.forEach { Store.deleteNotebook(it.id); if (section == "nb:${it.id}") section = "all" }
                        endSelect()
                    }
                    if (list.any { it.locked }) Gate.require("Delete locked folders") { go() } else go()
                },
                onDismiss = { deleteFolders = false })
        }
        folderMenu?.let { nb0 ->
            val nb = Store.notebooks.firstOrNull { it.id == nb0.id } ?: nb0
            FolderMenuSheet(pal, nb, onClose = { folderMenu = null },
                onRename = { folderMenu = null; menu = false; editNotebook = nb },
                onDelete = { folderMenu = null; deleteOne = nb })
        }
        deleteOne?.let { nb ->
            ConfirmSheet(pal, "Delete ${nb.name}?", "Its notes stay in All notes, outside any folder.", "Delete",
                onConfirm = {
                    val go = { Store.deleteNotebook(nb.id); if (section == "nb:${nb.id}") section = "all" }
                    if (nb.locked) Gate.require("Delete ${nb.name}") { go() } else go()
                },
                onDismiss = { deleteOne = null })
        }
        if (showSort) GlassSheet(pal, onDismiss = { showSort = false }) {
            SheetTitle("Sort", pal)
            NoteSort.values().forEach { m ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { SortState.set(m); showSort = false }
                        .padding(horizontal = 6.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Radio(SortState.mode == m, 22.dp)
                    Text(m.label, color = pal.text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        if (moving) MoveSheet(
            pal, onClose = { moving = false },
            onPick = { nb ->
                selected.forEach { id -> Store.get(id)?.let { Store.update(it.copy(notebookId = nb)) } }
                note = if (nb == null) "Removed from folder" else "Moved to ${Store.notebooks.firstOrNull { it.id == nb }?.name ?: "folder"}"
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

/** One tile of the grouped buttons on the right of the top bar: round on the outside ends, gently rounded inside. */
@Composable
private fun SegButton(g: G, pal: Pal, haze: HazeState?, first: Boolean, last: Boolean, tint: Color = pal.text, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val shape = RoundedCornerShape(
        topStart = if (first) 22.dp else 8.dp, bottomStart = if (first) 22.dp else 8.dp,
        topEnd = if (last) 22.dp else 8.dp, bottomEnd = if (last) 22.dp else 8.dp,
    )
    Box(
        Modifier.size(width = 42.dp, height = 44.dp).pressScale(src)
            .then(if (haze != null) Modifier.frosted(shape, pal, haze, elevation = 8.dp) else Modifier.glass(shape, pal))
            .clickable(interactionSource = src, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Glyph(g, tint, 19.dp, pressed) }
}

/**
 * The top bar: a round menu button on the left, a group of buttons on the right (search, view, sort, more),
 * the screen title between them once pinned, and the colour filter on its own row when it is open.
 * Search expands into a field across the bar.
 */
@Composable
private fun TopBar(
    haze: HazeState?, showTitle: Boolean, pal: Pal, title: String,
    searching: Boolean, query: String, onQuery: (String) -> Unit, onSearch: () -> Unit, onCloseSearch: () -> Unit,
    onMenu: () -> Unit, onSort: () -> Unit, onMore: () -> Unit,
    colorsOpen: Boolean, colorFilter: Int, onPick: (Int) -> Unit, onCloseColors: () -> Unit,
) {
    fun Modifier.surface(shape: androidx.compose.ui.graphics.Shape) =
        this.then(if (haze != null) Modifier.frosted(shape, pal, haze, elevation = 8.dp) else Modifier.glass(shape, pal))
    Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp)) {
        androidx.compose.animation.AnimatedContent(
            searching, label = "search",
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
        ) { open ->
            if (open) {
                val focus = remember { androidx.compose.ui.focus.FocusRequester() }
                LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: Exception) {} }
                Row(
                    Modifier.fillMaxWidth().height(44.dp).surface(RoundedCornerShape(22.dp)).padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconBtn(G.Back, pal.text, onClick = onCloseSearch)
                    androidx.compose.foundation.text.BasicTextField(
                        value = query, onValueChange = onQuery, singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(color = pal.text, fontSize = 17.sp),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(NotesBlue),
                        modifier = Modifier.weight(1f).focusRequester(focus),
                        decorationBox = { inner -> if (query.isEmpty()) Text("Search notes and files", color = pal.muted, fontSize = 17.sp); inner() },
                    )
                    if (query.isNotEmpty()) IconBtn(G.Close, pal.text) { onQuery("") }
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val menuSrc = remember { MutableInteractionSource() }
                    val menuPressed by menuSrc.collectIsPressedAsState()
                    Box(
                        Modifier.size(44.dp).pressScale(menuSrc).surface(CircleShape)
                            .clickable(interactionSource = menuSrc, indication = null, onClick = onMenu),
                        contentAlignment = Alignment.Center,
                    ) { Glyph(G.Menu, pal.text, 20.dp, menuPressed) }
                    Box(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        androidx.compose.animation.AnimatedVisibility(visible = showTitle, enter = fadeIn(tween(320)), exit = fadeOut(tween(220))) {
                            Text(title, color = pal.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        SegButton(G.Search, pal, haze, first = true, last = false, onClick = onSearch)
                        SegButton(G.SortLines, pal, haze, first = false, last = false, onClick = onSort)
                        SegButton(G.More, pal, haze, first = false, last = true, onClick = onMore)
                    }
                }
            }
        }
        AnimatedVisibility(
            colorsOpen && !searching,
            enter = fadeIn(tween(180)) + androidx.compose.animation.expandVertically(tween(220)),
            exit = fadeOut(tween(120)) + androidx.compose.animation.shrinkVertically(tween(180)),
        ) {
            Row(
                Modifier.padding(top = 8.dp).fillMaxWidth().height(48.dp).surface(RoundedCornerShape(24.dp)).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val allSource = remember { MutableInteractionSource() }
                Box(
                    Modifier.padding(start = 4.dp).pressScale(allSource).height(32.dp).clip(RoundedCornerShape(16.dp))
                        .border(1.5.dp, if (colorFilter == 0) pal.accent else Color.Transparent, RoundedCornerShape(16.dp))
                        .clickable(interactionSource = allSource, indication = null) { onPick(0) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("All", color = pal.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                LabelColors.forEachIndexed { i, c ->
                    val on = colorFilter == i + 1
                    val src = remember { MutableInteractionSource() }
                    Box(
                        Modifier.size(width = 34.dp, height = 44.dp).pressScale(src)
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
                IconBtn(G.Close, pal.muted, size = 18.dp, onClick = onCloseColors)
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
    n: Note, pal: Pal, stamp: String, delayMs: Long, view: ViewMode = ViewMode.SmallGrid,
    selectMode: Boolean = false, isSelected: Boolean = false, dragging: Boolean = false,
    onHold: () -> Unit = {}, onDragStart: (Offset) -> Unit = {}, onDrag: (Offset) -> Unit = {}, onDragEnd: () -> Unit = {},
    onClick: () -> Unit,
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val holdCb by rememberUpdatedState(onHold)
    val startCb by rememberUpdatedState(onDragStart)
    val dragCb by rememberUpdatedState(onDrag)
    val endCb by rememberUpdatedState(onDragEnd)
    val source = remember { MutableInteractionSource() }
    val density = LocalDensity.current
    val foldPx = with(density) { 17.dp.toPx() }
    val dens = density.density
    val hasFold = true   // every note has its folded corner; labelled notes colour it
    val locked = Gate.isLocked(n)
    // A bell shows on notes with a reminder still to come (or missed).
    val hasReminder = Reminders.live.any { it.noteId == n.id && (it.next() != null || it.overdue()) }

    // Entrance: rise 8 dp, scale up from 97%, fade in from 50%, staggered by position.
    var shown by remember(stamp, n.id) { mutableStateOf(false) }
    LaunchedEffect(stamp, n.id) { delay(delayMs.coerceAtMost(400)); shown = true }
    val a by animateFloatAsState(if (shown) 1f else 0.5f, tween(280), label = "a")
    val s by animateFloatAsState(if (shown) 1f else 0.97f, tween(280), label = "s")
    val ty by animateFloatAsState(if (shown) 0f else 8f, tween(280), label = "ty")
    val dim by animateFloatAsState(if (dragging) 0.35f else 1f, tween(200), label = "dim")

    val paper = if (locked) pal.lockedPaper else PaperColors[n.paper % PaperColors.size]
    // Solid, never see-through: the corner sits above the page, so no picture or words may show through it.
    val foldColor = if (n.label > 0) LabelColors[n.label - 1] else Color(0x38000000).compositeOver(paper)
    val dateText = Dates.stamp(n.updatedAt)
    val slop = with(density) { 10.dp.toPx() }

    // Holding selects the note with no other visual change; the drag ghost only appears once the finger moves.
    val root = Modifier.fillMaxWidth()
        .graphicsLayer { alpha = a * dim; scaleX = s; scaleY = s; translationY = with(density) { ty.dp.toPx() } }
        .onGloballyPositioned { origin = it.positionInRoot() }
        .holdToDrag(slop, { holdCb() }, { p -> startCb(origin + p) }, { p -> dragCb(origin + p) }, { endCb() })
        .clickable(interactionSource = source, indication = null, onClick = onClick)

    @Composable
    fun Card(mod: Modifier, big: Boolean, showRadio: Boolean) {
        Box(mod) {
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).then(if (hasFold) Modifier.clip(FoldShape(foldPx)) else Modifier).background(paper),
            ) {
                val cover = Store.covers[n.id]
                val words = remember(n.body, locked) { if (locked) "" else plainPreview(n.body.take(700)).trim() }
                if (!locked && cover != null) {
                    // A note with a picture leads with it, and keeps a line or two of its words.
                    Column(Modifier.fillMaxSize()) {
                        val pic = rememberThumb(cover)
                        Box(Modifier.fillMaxWidth().weight(1f).background(Color(0x14000000))) {
                            if (pic != null) androidx.compose.foundation.Image(pic, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                        }
                        if (words.isNotEmpty()) Text(
                            words, color = CardInk, fontSize = if (big) 13.sp else 11.sp, lineHeight = if (big) 17.sp else 14.sp,
                            maxLines = if (big) 3 else 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                        )
                    }
                } else if (!locked) {
                    Text(
                        words,
                        color = CardInk, fontSize = if (big) 13.sp else 11.sp, lineHeight = if (big) 18.sp else 15.sp,
                        maxLines = if (big) 8 else 5, overflow = TextOverflow.Clip,
                        modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = if (hasFold) 30.dp else 10.dp),
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Glyph(G.Lock, if (pal.dark) Color(0xFFB9C1CE) else CardInk, if (big) 36.dp else 28.dp, false) }
                }
            }
            if (showRadio) androidx.compose.animation.AnimatedVisibility(
                visible = selectMode, modifier = Modifier.padding(8.dp), enter = fadeIn(tween(150)), exit = fadeOut(tween(120)),
            ) { Radio(isSelected, 22.dp) }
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
    }

    @Composable
    fun Meta(titleSize: Int) {
        Text(n.title.ifBlank { "Untitled" }, color = pal.text, fontSize = titleSize.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(dateText, color = pal.muted, fontSize = 13.sp)
            if (n.favorite) Glyph(G.Star, Gold, 13.dp, false, filled = true)
            if (hasReminder) Glyph(G.Bell, NotesBlue, 13.dp, false)
        }
    }

    when (view) {
        ViewMode.LargeGrid, ViewMode.SmallGrid -> Column(root, horizontalAlignment = Alignment.CenterHorizontally) {
            val big = view == ViewMode.LargeGrid
            Card(Modifier.fillMaxWidth().height(if (big) 170.dp else 100.dp), big, true)
            Text(
                n.title.ifBlank { "Untitled" }, color = pal.text, fontSize = if (big) 15.sp else 14.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(dateText, color = pal.muted, fontSize = 12.sp)
                if (n.favorite) Glyph(G.Star, Gold, 13.dp, false, filled = true)
                if (hasReminder) Glyph(G.Bell, NotesBlue, 13.dp, false)
            }
        }
        ViewMode.List -> Column(root) {
            Card(Modifier.fillMaxWidth().height(130.dp), true, true)
            Column(Modifier.padding(start = 4.dp, top = 8.dp)) { Meta(16) }
        }
        ViewMode.SimpleList -> Row(root.padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Card(Modifier.size(76.dp), false, true)
            Column(Modifier.weight(1f).padding(start = 18.dp)) { Meta(17) }
        }
    }
}

// ---------- the side menu ----------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MenuRow(icon: G, label: String, count: Int, selected: Boolean, pal: Pal, tint: Color? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        Modifier.fillMaxWidth().height(50.dp).pressScale(source).clip(RoundedCornerShape(12.dp))
            .background(if (selected) pal.selected else Color.Transparent)
            .combinedClickable(interactionSource = source, indication = null, onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Glyph(icon, tint ?: pal.text, 21.dp, pressed)
        Text(label, fontSize = 16.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = pal.text,
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$count", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = pal.count)
    }
}

@Composable
private fun SideMenu(
    pal: Pal, section: String, count: (String) -> Int,
    onPick: (String) -> Unit, onTrash: () -> Unit, onSettings: () -> Unit, onManage: () -> Unit, onReminders: () -> Unit,
    onFolderHold: (Notebook) -> Unit,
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
                MenuRow(G.Bell, "Reminders", Reminders.live.count { !it.completed() }, false, pal) { onReminders() }
                MenuRow(G.Lock, "Locked notes", count("locked"), section == "locked", pal) { onPick("locked") }
                MenuRow(G.Clip, "Attachments", count("attach"), section == "attach", pal) { onPick("attach") }
                MenuRow(G.Trash, "Trash", count("trash"), false, pal) { onTrash() }
                Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth().height(1.dp).background(pal.divider))
                Store.notebooks.forEach { nb ->
                    MenuRow(G.Folder, nb.name, count("nb:${nb.id}"), section == "nb:${nb.id}", pal, folderColor(nb), onLongClick = { onFolderHold(nb) }) { onPick("nb:${nb.id}") }
                }
                val src = remember { MutableInteractionSource() }
                Box(
                    Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp).fillMaxWidth().height(44.dp).pressScale(src)
                        .clip(RoundedCornerShape(22.dp)).background(pal.btnSoft)
                        .clickable(interactionSource = src, indication = null, onClick = onManage),
                    contentAlignment = Alignment.Center,
                ) { Text("Manage folders", color = pal.text, fontWeight = FontWeight.SemiBold) }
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

/** Samsung-style round selector: an empty ring, or a ring with a blue dot. */
@Composable
fun Radio(on: Boolean, size: androidx.compose.ui.unit.Dp = 22.dp) {
    val dot by animateFloatAsState(if (on) 1f else 0f, tween(160), label = "dot")
    Box(
        Modifier.size(size).clip(CircleShape).background(if (on) Color.White else Color(0x80FFFFFF))
            .border(2.dp, if (on) NotesBlue else Color(0xFF8A94A3), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(size * 0.5f * dot).clip(CircleShape).background(NotesBlue)) }
}

@Composable
private fun RowScope.BarAction(g: G, label: String, pal: Pal, enabled: Boolean, danger: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val tint = if (!enabled) pal.muted.copy(alpha = 0.5f) else if (danger) pal.danger else pal.text
    Column(
        Modifier.weight(1f).fillMaxHeight().pressScale(src).clip(RoundedCornerShape(22.dp))
            .clickable(interactionSource = src, indication = null, enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.padding(top = 4.dp)) { Glyph(g, tint, 21.dp, pressed) }
        Text(label, color = tint, fontSize = 11.sp, fontWeight = FontWeight.Medium, modifier = Modifier.offset(y = (-2).dp))
    }
}

@Composable
private fun MoreItem(text: String, pal: Pal, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).pressScale(source, 0.97f).clickable(interactionSource = source, indication = null, onClick = onClick).padding(vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(text, fontSize = 17.sp, color = pal.text) }
}

val FolderColors = listOf(0xFF8BC34A, 0xFF4DD0E1, 0xFFFFC107, 0xFFFF8A65, 0xFFBA68C8, 0xFF64B5F6).map { Color(it) }
fun folderColor(nb: Notebook): Color =
    FolderColors[(if (nb.color >= 0) nb.color else (nb.id.hashCode() and 0x7fffffff)) % FolderColors.size]

/** A notebook drawn as a folder: coloured back, papers sticking out, and a blue frosted front with the count and name. */
@Composable
fun FolderCard(
    nb: Notebook, count: Int, width: Dp = 80.dp, highlight: Boolean = false, ghost: Boolean = false,
    selectMode: Boolean = false, isSelected: Boolean = false, onHold: () -> Unit = {},
    onBounds: (Rect) -> Unit = {},
    onDragStart: (Offset) -> Unit = {}, onDrag: (Offset) -> Unit = {}, onDragEnd: () -> Unit = {},
    onClick: () -> Unit = {},
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    // Only the sheets inside grow: a little on press, more while a note is dragged over the folder.
    val grow by animateFloatAsState(if (highlight) 1.16f else if (pressed) 1.08f else 1f, spring(dampingRatio = 0.7f, stiffness = 600f), label = "grow")
    val lifted by animateFloatAsState(if (highlight) 1.05f else 1f, spring(dampingRatio = 0.65f, stiffness = 600f), label = "lift")
    val faded by animateFloatAsState(if (ghost) 0.35f else 1f, tween(200), label = "ghost")
    val tint = folderColor(nb)
    var origin by remember { mutableStateOf(Offset.Zero) }
    val startCb by rememberUpdatedState(onDragStart)
    val dragCb by rememberUpdatedState(onDrag)
    val endCb by rememberUpdatedState(onDragEnd)
    val holdCb by rememberUpdatedState(onHold)
    Box(
        Modifier.width(width).height(width * 0.86f)
            .graphicsLayer { alpha = faded; scaleX = lifted; scaleY = lifted }
            .onGloballyPositioned { origin = it.positionInRoot(); onBounds(it.boundsInRoot()) }
            // Holding marks the folder. Only if the finger then travels does it become a drag, to merge.
            .holdToDrag(with(LocalDensity.current) { 24.dp.toPx() }, { holdCb() }, { p -> startCb(origin + p) }, { p -> dragCb(origin + p) }, { endCb() })
            .clickable(interactionSource = src, indication = null, onClick = onClick),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height; val r = 12.dp.toPx()
            clipPath(Path().apply { addRoundRect(RoundRect(0f, 0f, w, h, r, r)) }) {
                drawRect(tint)
                drawRect(Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x00FFFFFF)), 0f, h * 0.5f))
                if (count > 0) scale(grow, Offset(w / 2f, h / 2f)) {
                    drawRoundRect(Color(0xCCFFFFFF), Offset(w * 0.32f, h * 0.21f), Size(w * 0.5f, h * 0.5f), CornerRadius(5.dp.toPx()))
                    drawRoundRect(Color.White, Offset(w * 0.18f, h * 0.27f), Size(w * 0.5f, h * 0.5f), CornerRadius(5.dp.toPx()))
                }
                val front = Path().apply {
                    moveTo(0f, h * 0.30f); lineTo(w * 0.40f, h * 0.30f)
                    cubicTo(w * 0.50f, h * 0.30f, w * 0.52f, h * 0.42f, w * 0.62f, h * 0.42f)
                    lineTo(w, h * 0.42f); lineTo(w, h); lineTo(0f, h); close()
                }
                drawPath(front, Brush.verticalGradient(listOf(Color(0xB82E7FE3), Color(0xE0183E78)), h * 0.30f, h))
                drawPath(front, Color(0x22FFFFFF), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
            }
            if (highlight) drawRoundRect(Color.White, size = Size(w, h), cornerRadius = CornerRadius(r), style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            if (isSelected) drawRoundRect(NotesBlue, size = Size(w, h), cornerRadius = CornerRadius(r), style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx()))
        }
        if (selectMode) Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { Radio(isSelected, 18.dp) }
        // Sits in the middle of the blue front panel, which covers the lower 58%.
        Column(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().fillMaxHeight(0.58f).padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("$count", color = Color(0xCCFFFFFF), fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Medium)
            Text(nb.name, color = Color.White, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (nb.locked) Box(Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 6.dp)) { Glyph(G.Lock, Color(0xE6FFFFFF), 12.dp, false) }
    }
}


/** Long press on a folder in the side menu: colour, rename, delete. */
@Composable
private fun FolderMenuSheet(pal: Pal, nb: Notebook, onClose: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    val cur = (if (nb.color >= 0) nb.color else (nb.id.hashCode() and 0x7fffffff)) % FolderColors.size
    GlassSheet(pal, onClose) {
        SheetTitle(nb.name, pal)
        Text("Colour", color = pal.muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            FolderColors.forEachIndexed { i, c ->
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(c)
                        .border(if (i == cur) 3.dp else 0.dp, if (i == cur) pal.text else Color.Transparent, CircleShape)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { Store.setNotebookColor(nb.id, i) },
                    contentAlignment = Alignment.Center,
                ) { if (i == cur) Glyph(G.Tick, Color.White, 18.dp, false) }
            }
        }
        listOf(Triple("Rename", pal.text, onRename), Triple("Delete", pal.danger, onDelete)).forEach { (label, color, act) ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = act).padding(horizontal = 4.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) { Text(label, color = color, fontSize = 17.sp, fontWeight = FontWeight.Medium) }
        }
    }
}


/** What follows the finger while notes are dragged: up to three fanned sheets in their paper colours, and a count. */
@Composable
private fun NoteDragGhost(papers: List<Int>, count: Int) {
    val shown = papers.take(3)
    Box(Modifier.size(width = 96.dp, height = 112.dp)) {
        shown.withIndex().reversed().forEach { (i, p) ->
            Box(
                Modifier.align(Alignment.Center).offset(x = (i * 4).dp, y = (-i * 3).dp)
                    .graphicsLayer { rotationZ = i * 5f - if (shown.size > 1) 2f else 0f }
                    .size(width = 72.dp, height = 90.dp)
                    .shadow(if (i == 0) 10.dp else 4.dp, RoundedCornerShape(14.dp))
                    .clip(RoundedCornerShape(14.dp)).background(PaperColors[p % PaperColors.size])
                    .border(1.dp, Color(0x14000000), RoundedCornerShape(14.dp)),
            )
        }
        if (count > 1) Text(
            "$count", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 2.dp).clip(CircleShape).background(NotesBlue)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}


/**
 * Hold, then drag. After the hold fires, the finger belongs to this gesture: list scrolling stops, every move is
 * reported once it passes [slop], and the release is swallowed so the hold is not also read as a tap.
 * Positions are local to the element.
 */
fun Modifier.holdToDrag(
    slop: Float, onHold: () -> Unit, onStart: (Offset) -> Unit, onMove: (Offset) -> Unit, onEnd: () -> Unit,
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
        onHold()
        val start = held.position
        var moved = false
        while (true) {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            val c = ev.changes.firstOrNull { it.id == held.id } ?: break
            if (!c.pressed) { c.consume(); break }
            if (!moved && (c.position - start).getDistance() > slop) { moved = true; onStart(c.position) }
            if (moved) onMove(c.position)
            c.consume()
        }
        if (moved) onEnd()
    }
}
