package app.notes

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.CalendarContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

// ---------- snoozing ----------

/** Snooze choices: label and the time they end at, worked out from now. */
fun snoozeChoices(now: Long = System.currentTimeMillis()): List<Pair<String, Long>> {
    val c = Calendar.getInstance().apply { timeInMillis = now }
    val hour = c.get(Calendar.HOUR_OF_DAY)
    fun at(daysAhead: Int, h: Int) = Calendar.getInstance().apply {
        timeInMillis = now; add(Calendar.DAY_OF_YEAR, daysAhead); set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    return buildList {
        add("10 minutes" to now + 10 * 60_000L)
        add("1 hour" to now + 60 * 60_000L)
        if (hour < 17) add("This evening, 6 PM" to at(0, 18)) else add("In 3 hours" to now + 3 * 60 * 60_000L)
        add("Tomorrow morning, 9 AM" to at(1, 9))
    }
}

/** The "Later…" button on a reminder notification: pick how long to snooze for. */
class SnoozeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        ThemeState.init(this); Reminders.init(this)
        blurBehind(radius = 100)
        val id = intent.getStringExtra("id") ?: run { finish(); return }
        val at = intent.getLongExtra("at", System.currentTimeMillis())
        val title = Reminders.get(id)?.title ?: "Reminder"
        setContent {
            CaptureTheme {
                SnoozeSheet(title) { until ->
                    if (until != null) {
                        getSystemService(android.app.NotificationManager::class.java).cancel(id.hashCode())
                        ReminderAlarms.snoozeUntil(this, id, at, until)
                    }
                    finish()
                }
            }
        }
    }
}

@Composable
private fun SnoozeSheet(title: String, onPick: (Long?) -> Unit) {
    val pal = LocalPal.current
    BackHandler { onPick(null) }
    Box(Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onPick(null) }) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 14.dp).navigationBarsPadding()
                .glass(RoundedCornerShape(24.dp), pal, fill = if (pal.dark) Color(0xD9161A21) else Color(0xD9FFFFFF))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(20.dp),
        ) {
            Text("Remind me again", color = pal.muted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(title, color = pal.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
            val fmt = SimpleDateFormat("EEE h:mm a", Locale.getDefault())
            snoozeChoices().forEach { (label, until) ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onPick(until) }.padding(horizontal = 6.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(G.Bell, NotesBlue, 20.dp, false)
                    Text(label, color = pal.text, fontSize = 17.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 14.dp).weight(1f))
                    Text(fmt.format(java.util.Date(until)), color = pal.muted, fontSize = 14.sp)
                }
            }
        }
    }
}

// ---------- morning summary ----------

/** One notification each morning with the day's reminders and tomorrow's birthdays. */
object MorningSummary {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    var on by mutableStateOf(true)
        private set
    var hour by mutableStateOf(8)
        private set
    private var loaded = false

    fun init(ctx: Context) {
        if (loaded) return
        loaded = true
        on = prefs(ctx).getBoolean("summary", true)
        hour = prefs(ctx).getInt("summaryHour", 8)
    }

    fun set(ctx: Context, on: Boolean = this.on, hour: Int = this.hour) {
        this.on = on; this.hour = hour
        prefs(ctx).edit().putBoolean("summary", on).putInt("summaryHour", hour).apply()
        ReminderAlarms.scheduleAll(ctx)
    }

    /** The next summary time, or null when it is turned off. */
    fun nextAt(ctx: Context, now: Long = System.currentTimeMillis()): Long? {
        init(ctx)
        if (!on) return null
        val c = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        if (c.timeInMillis <= now) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun post(ctx: Context) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val now = System.currentTimeMillis()
        val dayStart = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val dayEnd = dayStart + 86_400_000L
        val live = Reminders.live
        val today = live.mapNotNull { r -> r.next(dayStart - 1)?.takeIf { it < dayEnd }?.let { r to it } }.sortedBy { it.second }
        val overdue = live.filter { it.overdue(dayStart) }
        val tomorrow = live.filter { it.category == RCategory.Birthday || it.category == RCategory.Anniversary }
            .filter { r -> r.next(dayEnd - 1)?.let { it < dayEnd + 86_400_000L } == true }
        if (today.isEmpty() && overdue.isEmpty() && tomorrow.isEmpty()) return
        val time = SimpleDateFormat("h:mm a", Locale.getDefault())
        val lines = buildList {
            today.forEach { (r, t) -> add((if (r.allDay) "Today" else time.format(java.util.Date(t))) + "  " + r.title.ifBlank { "Reminder" }) }
            if (overdue.isNotEmpty()) add("Overdue: " + overdue.joinToString(", ") { it.title.ifBlank { "Reminder" } })
            tomorrow.forEach { add("Tomorrow  " + it.title) }
        }
        val title = when {
            today.isEmpty() -> "Nothing due today"
            today.size == 1 -> "1 reminder today"
            else -> "${today.size} reminders today"
        }
        ReminderAlarms.ensureChannel(ctx)
        val open = android.app.PendingIntent.getActivity(
            ctx, 777_002,
            android.content.Intent(ctx, MainActivity::class.java).putExtra("screen", "reminders")
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val style = NotificationCompat.InboxStyle()
        lines.take(7).forEach { style.addLine(it) }
        if (lines.size > 7) style.setSummaryText("+${lines.size - 7} more")
        val n = NotificationCompat.Builder(ctx, ReminderAlarms.CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_bell)
            .setColor(NotesBlue.toArgb())
            .setContentTitle(title)
            .setContentText(lines.first())
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        ctx.getSystemService(android.app.NotificationManager::class.java).notify(777_001, n)
    }
}

// ---------- calendar import ----------

/** A yearly event found in the phone's calendars (birthdays from contacts, anniversaries). */
data class CalendarFind(val key: String, val title: String, val month: Int, val day: Int, val category: RCategory, val source: String)

object CalendarImport {
    fun allowed(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Birthdays and other yearly events in the next year, one per event, minus ones already in Reminders. */
    fun find(ctx: Context): List<CalendarFind> {
        if (!allowed(ctx)) return emptyList()
        val now = System.currentTimeMillis()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
            .appendPath(now.toString()).appendPath((now + 366L * 86_400_000L).toString()).build()
        val cols = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.CALENDAR_DISPLAY_NAME, CalendarContract.Instances.RRULE,
        )
        val seen = HashSet<Long>()
        val out = ArrayList<CalendarFind>()
        try {
            ctx.contentResolver.query(uri, cols, null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    if (!seen.add(id)) continue
                    val title = c.getString(1)?.trim().orEmpty()
                    if (title.isEmpty()) continue
                    val begin = c.getLong(2)
                    val allDay = c.getInt(3) == 1
                    val cal = c.getString(4).orEmpty()
                    val rule = c.getString(5).orEmpty()
                    val birthdays = cal.contains("birthday", true) || cal.contains("contacts", true)
                    val yearly = rule.contains("FREQ=YEARLY", true)
                    if (!birthdays && !yearly) continue
                    // All-day events are stored at midnight UTC; read the date in UTC so it does not slip a day.
                    val d = Calendar.getInstance(if (allDay) TimeZone.getTimeZone("UTC") else TimeZone.getDefault()).apply { timeInMillis = begin }
                    val lower = title.lowercase()
                    val cat = when {
                        lower.contains("anniversary") -> RCategory.Anniversary
                        birthdays || lower.contains("birthday") || lower.contains("bday") -> RCategory.Birthday
                        else -> RCategory.Other
                    }
                    out.add(CalendarFind("$id", title, d.get(Calendar.MONTH), d.get(Calendar.DAY_OF_MONTH), cat, cal))
                }
            }
        } catch (_: Exception) { return emptyList() }
        // Leave out anything already added (same name on the same day of the year).
        val have = Reminders.live.map { r ->
            val c = Calendar.getInstance().apply { timeInMillis = r.anchor }
            Triple(r.title.trim().lowercase(), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
        }.toSet()
        return out.filter { Triple(it.title.lowercase(), it.month, it.day) !in have }.sortedWith(compareBy({ it.month }, { it.day }))
    }

    /** Adds the picked events as yearly, all-day reminders. */
    fun add(picked: List<CalendarFind>) {
        picked.forEach { f ->
            val c = Calendar.getInstance().apply {
                set(Calendar.MONTH, f.month); set(Calendar.DAY_OF_MONTH, f.day)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            Reminders.save(Reminder(title = f.title, category = f.category, anchor = c.timeInMillis, allDay = true, repeat = Repeat.Yearly))
        }
    }
}

/** The calendar import list: everything ticked to start with. */
@Composable
fun CalendarImportSheet(pal: Pal, finds: List<CalendarFind>, onDone: (Int) -> Unit) {
    var picked by remember { mutableStateOf(finds.map { it.key }.toSet()) }
    val fmt = SimpleDateFormat("d MMMM", Locale.getDefault())
    GlassSheet(pal, onDismiss = { onDone(-1) }) {
        SheetTitle("Import from calendar", pal)
        if (finds.isEmpty()) {
            Text("No new birthdays or yearly events were found in this phone's calendars.", color = pal.muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 18.dp))
            GhostPill("Close", pal) { onDone(-1) }
            return@GlassSheet
        }
        Text("Each one becomes a yearly reminder, with an alert the day before.", color = pal.muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 10.dp))
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
            finds.forEach { f ->
                val on = f.key in picked
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .clickable { picked = if (on) picked - f.key else picked + f.key }.padding(horizontal = 4.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(if (on) NotesBlue else Color.Transparent)
                            .border(2.dp, if (on) NotesBlue else pal.muted, RoundedCornerShape(7.dp)),
                        contentAlignment = Alignment.Center,
                    ) { if (on) Glyph(G.Tick, Color.White, 15.dp, false) }
                    Column(Modifier.weight(1f)) {
                        Text(f.title, color = pal.text, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                        val d = Calendar.getInstance().apply { set(Calendar.MONTH, f.month); set(Calendar.DAY_OF_MONTH, f.day) }
                        Text(fmt.format(d.time) + " · " + f.category.label, color = pal.muted, fontSize = 13.sp)
                    }
                    Box(Modifier.size(9.dp).clip(CircleShape).background(f.category.color))
                }
            }
        }
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val list = finds.filter { it.key in picked }
            PrimaryPill(if (list.size == 1) "Import 1" else "Import ${list.size}", enabled = list.isNotEmpty(), onClick = {
                CalendarImport.add(list); onDone(list.size)
            })
            GhostPill("Cancel", pal) { onDone(-1) }
        }
    }
}
