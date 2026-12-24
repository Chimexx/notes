package app.notes

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import dev.chrisbanes.haze.haze

// ---------- the Reminders screen ----------

@Composable
fun RemindersScreen(onOpenNote: (String) -> Unit = {}, onBack: () -> Unit) {
    val pal = LocalPal.current
    val ctx = LocalContext.current
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var tab by rememberSaveable { mutableStateOf(0) } // 0 upcoming, 1 completed
    var cat by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Reminder?>(null) }
    var isNew by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }
    var askClear by remember { mutableStateOf(false) }
    LaunchedEffect(toast) { if (toast.isNotEmpty()) { kotlinx.coroutines.delay(2200); toast = "" } }
    // Keeps relative times ("Today, 5:00 PM") and the Upcoming/Completed split fresh while the screen is open.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(30_000); now = System.currentTimeMillis() } }

    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) toast = "Notifications are off, so reminders will only show here"
    }
    fun ensureNotify() {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Birthdays and yearly events from the phone's calendars.
    var finds by remember { mutableStateOf<List<CalendarFind>?>(null) }
    val askCalendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) finds = CalendarImport.find(ctx) else toast = "Calendar access is needed to import birthdays"
    }
    fun importCalendar() {
        if (CalendarImport.allowed(ctx)) finds = CalendarImport.find(ctx) else askCalendar.launch(Manifest.permission.READ_CALENDAR)
    }

    BackHandler(onBack = onBack)
    val live = Reminders.live
    val upcoming = live.filter { !it.completed(now) }
    val done = live.filter { it.completed(now) }
    val haze = remember { dev.chrisbanes.haze.HazeState() }
    val shown = (if (tab == 0) upcoming else done).filter { cat == null || it.category.key == cat }

    Box(Modifier.fillMaxSize().background(pal.screen)) {
        LazyColumn(
            Modifier.fillMaxSize().haze(haze),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = top, bottom = bottom + 120.dp),
        ) {
            item {
                Box(Modifier.fillMaxWidth().height(maxOf(190.dp, (LocalConfiguration.current.screenHeightDp * 0.26f).dp))) {
                    Box(Modifier.padding(top = 8.dp)) { IconBtn(G.Back, pal.text, onClick = onBack) }
                    Box(Modifier.align(Alignment.TopEnd).padding(top = 8.dp)) { IconBtn(G.Cal, pal.text) { importCalendar() } }
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Reminders", color = pal.text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "${upcoming.size} upcoming · ${done.size} completed", color = pal.muted, fontSize = 15.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
            item { Tabs(pal, tab) { tab = it } }
            item {
                LazyRow(
                    Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item { Chip("All", cat == null, pal, null) { cat = null } }
                    items(RCategory.values().toList()) { c ->
                        Chip(c.label, cat == c.key, pal, c.color) { cat = if (cat == c.key) null else c.key }
                    }
                }
            }
            if (shown.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Glyph(if (tab == 0) G.Bell else G.Tick, pal.muted, 40.dp, false)
                    Text(
                        if (tab == 0) "Nothing coming up" else "No completed reminders",
                        color = pal.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp),
                    )
                    Text(
                        if (tab == 0) "Tap + and type something like\n“Call mum tomorrow at 5pm” or “Ada’s birthday 12 March”."
                        else "Reminders you tick off show here.",
                        color = pal.muted, fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 20.sp, modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            if (tab == 0) {
                // Missed one-offs stay at the top until they are ticked off.
                val late = shown.filter { it.overdue(now) }.sortedByDescending { it.anchor }
                if (late.isNotEmpty()) {
                    item(key = "gOverdue") { GroupTitle("Overdue", pal, pal.danger) }
                    items(late, key = { "o" + it.id }) { r -> ReminderRow(r, now, pal, onOpen = { isNew = false; editing = r }, onNote = onOpenNote) }
                }
                val pinned = shown.filter { it.pinned && !it.overdue(now) }.sortedBy { it.next(now) ?: Long.MAX_VALUE }
                val rest = shown.filter { !it.pinned && !it.overdue(now) }.sortedBy { it.next(now) ?: Long.MAX_VALUE }
                if (pinned.isNotEmpty()) {
                    item { GroupTitle("Pinned", pal) }
                    items(pinned, key = { "p" + it.id }) { r -> ReminderRow(r, now, pal, onOpen = { isNew = false; editing = r }, onNote = onOpenNote) }
                }
                rest.groupBy { bucket(it.next(now) ?: 0, now) }.forEach { (name, list) ->
                    item(key = "g$name") { GroupTitle(name, pal) }
                    items(list, key = { it.id }) { r -> ReminderRow(r, now, pal, onOpen = { isNew = false; editing = r }, onNote = onOpenNote) }
                }
            } else {
                if (shown.isNotEmpty()) item { Spacer(Modifier.height(10.dp)) }
                items(shown.sortedByDescending { maxOf(it.anchor, it.doneThrough) }, key = { it.id }) { r ->
                    ReminderRow(r, now, pal, onOpen = { isNew = false; editing = r }, onNote = onOpenNote)
                }
                // A quiet action after the list, out of the way of the reminders themselves.
                if (shown.isNotEmpty()) item {
                    Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.Center) {
                        val src = remember { MutableInteractionSource() }
                        Row(
                            Modifier.pressScale(src).height(40.dp).clip(RoundedCornerShape(20.dp))
                                .clickable(interactionSource = src, indication = null) { askClear = true }.padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Glyph(G.Trash, pal.danger, 17.dp, false)
                            Text("Clear completed", color = pal.danger, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }

        // New reminder
        val addSrc = remember { MutableInteractionSource() }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = bottom + 22.dp).size(60.dp).pressScale(addSrc)
                .clip(CircleShape).background(NotesBlue)
                .clickable(interactionSource = addSrc, indication = null) { isNew = true; editing = Reminder() },
            contentAlignment = Alignment.Center,
        ) { Glyph(G.Plus, Color.White, 28.dp, false) }

        if (toast.isNotEmpty()) Box(
            Modifier.align(Alignment.BottomCenter).padding(start = 14.dp, end = 14.dp, bottom = bottom + 100.dp)
                .frosted(RoundedCornerShape(20.dp), pal, haze, fill = pal.glassMenu).padding(horizontal = 18.dp, vertical = 10.dp),
        ) { Text(toast, color = pal.text, fontSize = 14.sp) }
    }

    editing?.let { r ->
        GlassSheet(pal, onDismiss = { editing = null }, scroll = false) {
            ReminderEditor(
                pal, r, isNew,
                onSave = { saved -> Reminders.save(saved); editing = null; ensureNotify(); toast = "Reminder set for " + whenText(saved.next() ?: saved.anchor, saved.allDay) },
                onDelete = { Reminders.delete(r.id); editing = null; toast = "Reminder deleted" },
                onCancel = { editing = null },
            )
        }
    }
    finds?.let { list ->
        CalendarImportSheet(pal, list) { n ->
            finds = null
            if (n > 0) { ensureNotify(); toast = if (n == 1) "1 reminder added" else "$n reminders added" }
        }
    }
    if (askClear) GlassSheet(pal, onDismiss = { askClear = false }) {
        SheetTitle("Clear completed reminders?", pal)
        Text("They are removed from all your devices.", color = pal.muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryPill("Clear", onClick = { done.forEach { Reminders.delete(it.id) }; askClear = false })
            GhostPill("Cancel", pal) { askClear = false }
        }
    }
}

private fun bucket(at: Long, now: Long): String {
    val day = { ms: Long -> Calendar.getInstance().apply { timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }.timeInMillis }
    val diff = Math.round((day(at) - day(now)) / 86_400_000.0).toInt()
    return when {
        diff <= 0 -> "Today"
        diff == 1 -> "Tomorrow"
        diff < 7 -> "This week"
        diff < 31 -> "This month"
        else -> "Later"
    }
}

@Composable
private fun GroupTitle(text: String, pal: Pal, color: Color = pal.text) {
    Text(text, color = color, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp))
}

@Composable
private fun Tabs(pal: Pal, tab: Int, onPick: (Int) -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(46.dp).glass(RoundedCornerShape(23.dp), pal).padding(4.dp)) {
        val half = maxWidth / 2
        val x by animateDpAsState(if (tab == 0) 0.dp else half, tween(220), label = "tab")
        Box(Modifier.offset(x = x).width(half).fillMaxHeight().clip(RoundedCornerShape(19.dp)).background(NotesBlue))
        Row(Modifier.fillMaxSize()) {
            listOf("Upcoming", "Completed").forEachIndexed { i, t ->
                val c by animateColorAsState(if (tab == i) Color.White else pal.text, tween(200), label = "tc")
                Box(
                    Modifier.weight(1f).fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onPick(i) },
                    contentAlignment = Alignment.Center,
                ) { Text(t, color = c, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
fun Chip(text: String, on: Boolean, pal: Pal, dot: Color?, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Row(
        Modifier.pressScale(src).height(36.dp).clip(RoundedCornerShape(18.dp))
            .background(if (on) NotesBlue.copy(alpha = if (pal.dark) 0.28f else 0.14f) else pal.btnSoft)
            .border(1.dp, if (on) NotesBlue else Color.Transparent, RoundedCornerShape(18.dp))
            .clickable(interactionSource = src, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (dot != null) Box(Modifier.size(9.dp).clip(CircleShape).background(dot))
        Text(text, color = if (on && !pal.dark) NotesBlue else pal.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun ReminderRow(r: Reminder, now: Long, pal: Pal, onOpen: () -> Unit, onNote: (String) -> Unit = {}) {
    val completed = r.completed(now)
    val late = r.overdue(now)
    val next = r.next(now)
    val src = remember { MutableInteractionSource() }
    var ticking by remember(r.id, r.doneThrough) { mutableStateOf(false) }
    val fill by animateFloatAsState(if (completed || ticking) 1f else 0f, tween(220), label = "tick")
    LaunchedEffect(ticking) { if (ticking) { kotlinx.coroutines.delay(260); Reminders.complete(r.id) } }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).pressScale(src, 0.98f).clip(RoundedCornerShape(20.dp)).background(pal.card)
            .clickable(interactionSource = src, indication = null, onClick = onOpen)
            .padding(start = 6.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Tick: finishes a one-off, or moves a repeating reminder on to its next time.
        Box(
            Modifier.size(44.dp).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                if (completed) Reminders.restore(r.id) else ticking = true
            },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(24.dp).clip(CircleShape).border(2.dp, r.category.color, CircleShape)
                    .background(r.category.color.copy(alpha = fill)),
                contentAlignment = Alignment.Center,
            ) { if (fill > 0.5f) Glyph(G.Tick, Color.White, 15.dp, false) }
        }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(
                r.title.ifBlank { "Untitled" }, color = if (completed) pal.muted else pal.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textDecoration = if (completed) TextDecoration.LineThrough else null,
            )
            Text(
                (if (late) "Overdue · " else "") + whenText(next ?: r.anchor, r.allDay, now), fontSize = 14.sp, modifier = Modifier.padding(top = 3.dp),
                color = if (late) pal.danger else if (!completed && next != null && next - now < 60 * 60_000L) NotesBlue else pal.muted,
            )
            Row(Modifier.padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(r.category.color.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(r.category.color))
                    Text(r.category.label, color = pal.text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
                // A reminder made from a note links back to it.
                val note = if (r.noteId.isEmpty()) null else Store.get(r.noteId)?.takeIf { it.trashedAt == null }
                if (note != null) Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(NotesBlue.copy(alpha = 0.14f))
                        .clickable { onNote(note.id) }.padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Glyph(G.Note, NotesBlue, 12.dp, false)
                    Text(note.title.ifBlank { "Note" }, color = NotesBlue, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 120.dp))
                }
                if (r.repeat != Repeat.None) Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(pal.btnSoft).padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Glyph(G.Cycle, pal.muted, 12.dp, false)
                    Text(Recur.describe(r), color = pal.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (!completed) IconBtn(G.Pin, if (r.pinned) NotesBlue else pal.muted, size = 20.dp, filled = r.pinned) { Reminders.togglePin(r.id) }
    }
}

// ---------- the editor ----------

/**
 * Create or change a reminder. Typing the title offers ready-made times (anything recognised in the words comes
 * first); the date, time, repeat and category can then be adjusted directly.
 */
@Composable
fun ReminderEditor(pal: Pal, initial: Reminder, isNew: Boolean, onSave: (Reminder) -> Unit, onDelete: () -> Unit, onCancel: () -> Unit) {
    val start = remember(initial.id) {
        if (initial.anchor > 0) initial
        else initial.copy(anchor = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis)
    }
    var title by remember(initial.id) { mutableStateOf(start.title) }
    var details by remember(initial.id) { mutableStateOf(start.details) }
    var at by remember(initial.id) { mutableLongStateOf(start.anchor) }
    var allDay by remember(initial.id) { mutableStateOf(start.allDay) }
    var repeat by remember(initial.id) { mutableStateOf(start.repeat) }
    var weekdays by remember(initial.id) { mutableIntStateOf(start.weekdays) }
    var category by remember(initial.id) { mutableStateOf(start.category) }
    var early by remember(initial.id) { mutableIntStateOf(start.early) }
    var nag by remember(initial.id) { mutableIntStateOf(start.nag) }
    var pinned by remember(initial.id) { mutableStateOf(start.pinned) }
    var picker by remember { mutableStateOf("") } // "", "date", "time"
    var chosen by remember { mutableStateOf<String?>(null) }
    var askDelete by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (isNew) try { focus.requestFocus() } catch (_: Exception) {} }

    if (askDelete) {
        SheetTitle("Delete this reminder?", pal)
        Text("It is removed from all your devices.", color = pal.muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PrimaryPill("Delete", onClick = onDelete)
            GhostPill("Keep", pal) { askDelete = false }
        }
        return
    }

    val draft = Reminder(
        id = start.id, title = title.trim(), details = details.trim(), category = category, anchor = at, allDay = allDay,
        repeat = repeat, weekdays = if (repeat == Repeat.Weekly) weekdays else 0, pinned = pinned,
        doneThrough = if (at != start.anchor || repeat != start.repeat) 0 else start.doneThrough, created = start.created,
        early = early, noteId = start.noteId, nag = nag,
    )
    val now = System.currentTimeMillis()
    val next = draft.next(now)
    val past = next == null
    val suggestions = remember(title) { Suggest.choices(title, System.currentTimeMillis()) }

    Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.8f).dp).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (isNew) "New reminder" else "Edit reminder", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = pal.text, modifier = Modifier.weight(1f))
            IconBtn(G.Pin, if (pinned) NotesBlue else pal.muted, size = 22.dp, filled = pinned) { pinned = !pinned }
        }
        BasicTextField(
            value = title, onValueChange = { title = it; chosen = null },
            textStyle = TextStyle(color = pal.text, fontSize = 20.sp, fontWeight = FontWeight.Medium),
            cursorBrush = SolidColor(NotesBlue),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).focusRequester(focus),
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(pal.btnSoft).padding(horizontal = 16.dp, vertical = 14.dp)) {
                    if (title.isEmpty()) Text("What should I remind you about?", color = pal.muted, fontSize = 20.sp)
                    inner()
                }
            },
        )

        // Suggestions
        LazyRow(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(suggestions, key = { it.label }) { s ->
                val on = chosen == s.label
                val src = remember { MutableInteractionSource() }
                Row(
                    Modifier.pressScale(src).height(38.dp).clip(RoundedCornerShape(19.dp))
                        .background(if (s.detected) NotesBlue.copy(alpha = if (pal.dark) 0.3f else 0.13f) else pal.btnSoft)
                        .border(1.dp, if (on || s.detected) NotesBlue else Color.Transparent, RoundedCornerShape(19.dp))
                        .clickable(interactionSource = src, indication = null) {
                            at = s.at; allDay = s.allDay; repeat = s.repeat; weekdays = s.weekdays
                            s.category?.let { category = it }
                            chosen = s.label; picker = ""
                        }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (s.detected) Glyph(G.Sparkle, NotesBlue, 14.dp, false)
                    Text(s.label, color = pal.text, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }

        // When
        Column(Modifier.fillMaxWidth().padding(top = 14.dp).clip(RoundedCornerShape(20.dp)).background(pal.btnSoft).padding(14.dp)) {
            Text(
                whenText(next ?: at, allDay), color = if (past) pal.danger else pal.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
            )
            Text(
                if (past) "This time has passed. Pick a later time or make it repeat." else if (repeat != Repeat.None) Recur.describe(draft) else "Does not repeat",
                color = if (past) pal.danger else pal.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp),
            )
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                PickButton(G.Cal, SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(java.util.Date(at)), picker == "date", pal) { picker = if (picker == "date") "" else "date" }
                if (!allDay) PickButton(G.Clock, SimpleDateFormat("h:mm a", Locale.getDefault()).format(java.util.Date(at)), picker == "time", pal) { picker = if (picker == "time") "" else "time" }
            }
            // All day gets its own row so it never has to squeeze in beside the date and time.
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { allDay = !allDay; if (allDay && picker == "time") picker = "" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("All day", color = pal.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
                ToggleSwitch(allDay, pal) { allDay = it; if (it && picker == "time") picker = "" }
            }
            AnimatedContent(picker, label = "picker", transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }) { p ->
                when (p) {
                    "date" -> CalendarPicker(at, pal) { y, m, d ->
                        at = Calendar.getInstance().apply { timeInMillis = at; set(y, m, d) }.timeInMillis; chosen = null
                    }
                    "time" -> TimePicker(at, pal) { h, min ->
                        at = Calendar.getInstance().apply { timeInMillis = at; set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, min); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
                        chosen = null
                    }
                    else -> Spacer(Modifier.height(0.dp))
                }
            }
        }

        // Repeat
        Label("Repeat", pal)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Repeat.values().toList()) { rp -> Chip(rp.short, repeat == rp, pal, null) { repeat = rp; chosen = null } }
        }
        AnimatedVisibility(repeat == Repeat.Weekly, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            val own = Recur.bit(Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.DAY_OF_WEEK))
            val mask = if (weekdays == 0) own else weekdays
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, l ->
                    val on = mask and (1 shl i) != 0
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(if (on) NotesBlue else pal.btnSoft)
                            .clickable { val m = mask xor (1 shl i); weekdays = if (m == 0) own else m },
                        contentAlignment = Alignment.Center,
                    ) { Text(l, color = if (on) Color.White else pal.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        }

        // Early alert: a heads-up before the time, like a day before a birthday.
        Label("Early alert", pal)
        val earlyNow = Reminder.earlyFor(early, allDay, category)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(Reminder.earlyChoices.filter { !(allDay && it.first in 1 until 1440) }) { (m, label) ->
                Chip(label, earlyNow == m, pal, null) { early = m }
            }
        }

        // Repeat until done: for bills and medicine, it keeps ringing until it is ticked off.
        Label("Keep reminding until done", pal)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(0 to "Off", 15 to "Every 15 min", 30 to "Every 30 min", 60 to "Every hour")) { (m, label) ->
                Chip(label, nag == m, pal, null) { nag = m }
            }
        }

        // Category
        Label("Category", pal)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(RCategory.values().toList()) { c -> Chip(c.label, category == c, pal, c.color) { category = c } }
        }

        // Details
        BasicTextField(
            value = details, onValueChange = { details = it },
            textStyle = TextStyle(color = pal.text, fontSize = 16.sp),
            cursorBrush = SolidColor(NotesBlue),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(16.dp)).background(pal.btnSoft).padding(horizontal = 16.dp, vertical = 14.dp)) {
                    if (details.isEmpty()) Text("Add details", color = pal.muted, fontSize = 16.sp)
                    inner()
                }
            },
        )

        Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            PrimaryPill(if (isNew) "Set reminder" else "Save", enabled = title.isNotBlank() && !past, onClick = { onSave(draft) })
            GhostPill("Cancel", pal, onClick = onCancel)
            if (!isNew) {
                Spacer(Modifier.weight(1f))
                IconBtn(G.Trash, pal.danger) { askDelete = true }
            }
        }
    }
}

@Composable
private fun Label(text: String, pal: Pal) {
    Text(text, color = pal.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp, start = 2.dp))
}

@Composable
private fun PickButton(g: G, text: String, on: Boolean, pal: Pal, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Row(
        Modifier.pressScale(src).height(38.dp).clip(RoundedCornerShape(12.dp))
            .background(if (on) NotesBlue else if (pal.dark) Color(0x24FFFFFF) else Color.White)
            .clickable(interactionSource = src, indication = null, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Glyph(g, if (on) Color.White else pal.text, 17.dp, false)
        Text(text, color = if (on) Color.White else pal.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun ToggleSwitch(on: Boolean, pal: Pal, onChange: (Boolean) -> Unit) {
    val x by animateDpAsState(if (on) 20.dp else 0.dp, tween(180), label = "sw")
    val bg by animateColorAsState(if (on) NotesBlue else pal.muted.copy(alpha = 0.4f), tween(180), label = "swbg")
    Box(
        Modifier.size(width = 46.dp, height = 26.dp).clip(RoundedCornerShape(13.dp)).background(bg)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onChange(!on) }.padding(3.dp),
    ) { Box(Modifier.offset(x = x).size(20.dp).clip(CircleShape).background(Color.White)) }
}

/** A month at a time; today has a ring, the chosen day is filled. Monday first. */
@Composable
fun CalendarPicker(selected: Long, pal: Pal, onPick: (Int, Int, Int) -> Unit) {
    val sel = Calendar.getInstance().apply { timeInMillis = selected }
    var month by remember { mutableStateOf(Calendar.getInstance().apply { timeInMillis = selected; set(Calendar.DAY_OF_MONTH, 1) }.timeInMillis) }
    val m = Calendar.getInstance().apply { timeInMillis = month }
    val today = Calendar.getInstance()
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(m.time), color = pal.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 4.dp))
            IconBtn(G.ChevL, pal.text, size = 20.dp) { month = (m.clone() as Calendar).apply { add(Calendar.MONTH, -1) }.timeInMillis }
            IconBtn(G.ChevR, pal.text, size = 20.dp) { month = (m.clone() as Calendar).apply { add(Calendar.MONTH, 1) }.timeInMillis }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                Text(it, color = pal.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
            }
        }
        val lead = (m.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val count = m.getActualMaximum(Calendar.DAY_OF_MONTH)
        val rows = (lead + count + 6) / 7
        for (row in 0 until rows) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                for (col in 0 until 7) {
                    val d = row * 7 + col - lead + 1
                    Box(Modifier.weight(1f).height(40.dp), contentAlignment = Alignment.Center) {
                        if (d in 1..count) {
                            val isSel = sel.get(Calendar.YEAR) == m.get(Calendar.YEAR) && sel.get(Calendar.MONTH) == m.get(Calendar.MONTH) && sel.get(Calendar.DAY_OF_MONTH) == d
                            val isToday = today.get(Calendar.YEAR) == m.get(Calendar.YEAR) && today.get(Calendar.MONTH) == m.get(Calendar.MONTH) && today.get(Calendar.DAY_OF_MONTH) == d
                            val isPast = Calendar.getInstance().apply { timeInMillis = month; set(Calendar.DAY_OF_MONTH, d); set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59) }.timeInMillis < today.timeInMillis
                            Box(
                                Modifier.size(36.dp).clip(CircleShape)
                                    .background(if (isSel) NotesBlue else Color.Transparent)
                                    .border(1.5.dp, if (isToday && !isSel) NotesBlue else Color.Transparent, CircleShape)
                                    .clickable { onPick(m.get(Calendar.YEAR), m.get(Calendar.MONTH), d) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$d", fontSize = 15.sp, fontWeight = if (isSel || isToday) FontWeight.SemiBold else FontWeight.Normal,
                                    color = when { isSel -> Color.White; isPast -> pal.muted.copy(alpha = 0.6f); else -> pal.text },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Hour and minute wheels with an AM/PM switch, and common times one tap away. */
@Composable
fun TimePicker(selected: Long, pal: Pal, onPick: (Int, Int) -> Unit) {
    val c = Calendar.getInstance().apply { timeInMillis = selected }
    val h24 = c.get(Calendar.HOUR_OF_DAY)
    val min = c.get(Calendar.MINUTE)
    val pm = h24 >= 12
    val h12 = if (h24 % 12 == 0) 12 else h24 % 12
    fun emit(h: Int, m: Int, isPm: Boolean) = onPick((h % 12) + if (isPm) 12 else 0, m)
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Wheel((1..12).toList(), h12, pal, Modifier.width(70.dp), label = { "$it" }) { emit(it, min, pm) }
            Text(":", color = pal.text, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 4.dp))
            Wheel((0..59).toList(), min, pal, Modifier.width(70.dp), label = { "%02d".format(it) }) { emit(h12, it, pm) }
            Column(Modifier.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("AM" to false, "PM" to true).forEach { (t, v) ->
                    Box(
                        Modifier.size(width = 54.dp, height = 36.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (pm == v) NotesBlue else if (pal.dark) Color(0x24FFFFFF) else Color.White)
                            .clickable { emit(h12, min, v) },
                        contentAlignment = Alignment.Center,
                    ) { Text(t, color = if (pm == v) Color.White else pal.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
        LazyRow(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(9 to 0, 12 to 0, 15 to 0, 18 to 0, 21 to 0)) { (h, m) ->
                val label = (if (h % 12 == 0) 12 else h % 12).toString() + (if (h < 12) " AM" else " PM")
                Chip(label, h24 == h && min == m, pal, null) { onPick(h, m) }
            }
        }
    }
}

/** A scrolling column of values that settles on one; the middle row is the choice. */
@Composable
private fun <T> Wheel(values: List<T>, value: T, pal: Pal, modifier: Modifier, label: (T) -> String, onPick: (T) -> Unit) {
    val itemH = 40.dp
    val start = values.indexOf(value).coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val fling = rememberSnapFlingBehavior(lazyListState = state)
    val halfPx = with(androidx.compose.ui.platform.LocalDensity.current) { (itemH / 2).toPx() }
    val current by androidx.compose.runtime.rememberUpdatedState(value)
    val pick by androidx.compose.runtime.rememberUpdatedState(onPick)
    // Follow outside changes (a quick-time chip, AM/PM) without fighting a scroll in progress.
    LaunchedEffect(start) { if (!state.isScrollInProgress && state.firstVisibleItemIndex != start) state.animateScrollToItem(start) }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { moving ->
            if (!moving) {
                val idx = state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > halfPx) 1 else 0
                val v = values.getOrNull(idx.coerceIn(0, values.lastIndex))
                if (v != null && v != current) pick(v)
            }
        }
    }
    Box(modifier.height(itemH * 3), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().height(itemH).clip(RoundedCornerShape(12.dp)).background(NotesBlue.copy(alpha = if (pal.dark) 0.25f else 0.12f)))
        LazyColumn(state = state, flingBehavior = fling, contentPadding = PaddingValues(vertical = itemH), modifier = Modifier.fillMaxSize()) {
            items(values.size) { i ->
                val center = state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > halfPx) 1 else 0
                Box(Modifier.fillMaxWidth().height(itemH), contentAlignment = Alignment.Center) {
                    Text(
                        label(values[i]), fontSize = if (i == center) 24.sp else 18.sp,
                        fontWeight = if (i == center) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (i == center) pal.text else pal.muted.copy(alpha = 0.7f),
                    )
                }
            }
        }
    }
}
