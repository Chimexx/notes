package app.notes

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.UUID

// ---------- model ----------

enum class Repeat(val key: String, val label: String, val short: String) {
    None("none", "Once", "Once"),
    Daily("daily", "Every day", "Daily"),
    Weekly("weekly", "Every week", "Weekly"),
    Monthly("monthly", "Every month", "Monthly"),
    Yearly("yearly", "Every year", "Yearly");

    companion object { fun of(k: String?) = values().firstOrNull { it.key == k } ?: None }
}

enum class RCategory(val key: String, val label: String, val color: Color) {
    Personal("personal", "Personal", Color(0xFF257DE0)),
    Work("work", "Work", Color(0xFF8352C6)),
    Birthday("birthday", "Birthday", Color(0xFFE0457B)),
    Anniversary("anniversary", "Anniversary", Color(0xFFCF4141)),
    Bills("bills", "Bills", Color(0xFF2F9155)),
    Health("health", "Health", Color(0xFF18A0A6)),
    Other("other", "Other", Color(0xFF7A8494));

    companion object { fun of(k: String?) = values().firstOrNull { it.key == k } ?: Personal }
}

/**
 * A reminder. [anchor] is the first time it is due; repeats are worked out from it, so a monthly reminder on
 * the 31st lands on the last day of shorter months and a yearly one on 29 Feb falls on 28 Feb in other years.
 * Every occurrence up to [doneThrough] has been dealt with. [weekdays] is a bit set, bit 0 = Monday … bit 6 = Sunday,
 * used by weekly reminders (empty means the anchor's weekday).
 */
data class Reminder(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val details: String = "",
    val category: RCategory = RCategory.Personal,
    val anchor: Long = 0,
    val allDay: Boolean = false,
    val repeat: Repeat = Repeat.None,
    val weekdays: Int = 0,
    val pinned: Boolean = false,
    val doneThrough: Long = 0,
    val created: Long = System.currentTimeMillis(),
    val updated: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
    /** Minutes before the time for an early heads-up; -1 picks it from the kind of reminder. */
    val early: Int = -1,
    /** The note this reminder is about, if any; its notification opens that note. */
    val noteId: String = "",
    /** Minutes between repeat alerts until it is marked done; 0 rings once. */
    val nag: Int = 0,
) {
    /** The early heads-up actually used: a day ahead for all-day reminders, birthdays and anniversaries. */
    fun earlyMinutes() = earlyFor(early, allDay, category)

    /** The next time this is due after [after] that has not been dealt with, or null if there is none. */
    fun next(after: Long = System.currentTimeMillis()): Long? = Recur.next(this, maxOf(after, doneThrough))

    /** One-off reminders whose time has passed, or that were ticked off, are complete. Repeating ones never are. */
    /** One-off reminders that were ticked off are complete. Repeating ones never are. */
    fun completed(@Suppress("UNUSED_PARAMETER") now: Long = System.currentTimeMillis()) = repeat == Repeat.None && doneThrough >= anchor

    /** A one-off whose time has passed without being ticked off. */
    fun overdue(now: Long = System.currentTimeMillis()) = repeat == Repeat.None && doneThrough < anchor && anchor <= now

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("title", title).put("details", details).put("category", category.key)
        .put("anchor", anchor).put("allDay", allDay).put("repeat", repeat.key).put("weekdays", weekdays)
        .put("pinned", pinned).put("doneThrough", doneThrough).put("created", created).put("updated", updated).put("deleted", deleted).put("early", early).put("noteId", noteId).put("nag", nag)

    companion object {
        fun fromJson(o: JSONObject) = Reminder(
            o.getString("id"), o.optString("title"), o.optString("details"), RCategory.of(o.optString("category")),
            o.optLong("anchor"), o.optBoolean("allDay"), Repeat.of(o.optString("repeat")), o.optInt("weekdays"),
            o.optBoolean("pinned"), o.optLong("doneThrough"), o.optLong("created"), o.optLong("updated"), o.optBoolean("deleted"),
            early = o.optInt("early", -1), noteId = o.optString("noteId"), nag = o.optInt("nag"),
        )

        fun earlyFor(early: Int, allDay: Boolean, category: RCategory) =
            if (early >= 0) early else if (allDay || category == RCategory.Birthday || category == RCategory.Anniversary) 1440 else 0

        /** Early alert choices, in minutes, with their labels. */
        val earlyChoices = listOf(0 to "None", 60 to "1 hour before", 1440 to "1 day before", 4320 to "3 days before", 10080 to "1 week before")

        /** How far off the time is, for the early heads-up: "Tomorrow", "In 3 days, 5:00 PM", "In 1 hour". */
        fun leadText(minutes: Int, allDay: Boolean, at: Long): String {
            val time = SimpleDateFormat("h:mm a", Locale.getDefault()).format(java.util.Date(at))
            val days = minutes / 1440
            val when_ = when {
                minutes < 1440 -> if (minutes % 60 == 0) "In ${minutes / 60} hour${if (minutes >= 120) "s" else ""}" else "In $minutes minutes"
                days == 1 -> "Tomorrow"
                days == 7 -> "Next week"
                else -> "In $days days"
            }
            return if (allDay || minutes < 1440) (if (allDay) when_ else "$when_ · $time") else (if (days == 1) "Tomorrow at $time" else "$when_, $time")
        }

    }
}

// ---------- recurrence ----------

object Recur {
    private fun cal(ms: Long) = Calendar.getInstance().apply { timeInMillis = ms }

    /** Bit for a Calendar weekday, Monday = bit 0. */
    fun bit(calDay: Int) = 1 shl ((calDay + 5) % 7)

    fun next(r: Reminder, after: Long): Long? {
        if (r.anchor <= 0) return null
        if (r.repeat == Repeat.None) return if (r.anchor > after) r.anchor else null
        if (r.anchor > after) {
            // A weekly reminder with chosen days may still have an earlier day in the anchor's week; the anchor itself counts.
            if (r.repeat != Repeat.Weekly || r.weekdays == 0 || r.weekdays and bit(cal(r.anchor).get(Calendar.DAY_OF_WEEK)) != 0) return r.anchor
        }
        val a = cal(r.anchor)
        return when (r.repeat) {
            Repeat.Daily -> {
                val c = cal(r.anchor)
                if (c.timeInMillis <= after) {
                    val days = ((after - r.anchor) / 86_400_000L).toInt()
                    c.add(Calendar.DAY_OF_YEAR, days)
                    while (c.timeInMillis <= after) c.add(Calendar.DAY_OF_YEAR, 1)
                }
                c.timeInMillis
            }
            Repeat.Weekly -> {
                val mask = if (r.weekdays == 0) bit(a.get(Calendar.DAY_OF_WEEK)) else r.weekdays
                val c = cal(maxOf(after, r.anchor - 1))
                c.set(Calendar.HOUR_OF_DAY, a.get(Calendar.HOUR_OF_DAY)); c.set(Calendar.MINUTE, a.get(Calendar.MINUTE))
                c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
                repeat(9) {
                    if (c.timeInMillis > after && c.timeInMillis >= r.anchor && mask and bit(c.get(Calendar.DAY_OF_WEEK)) != 0) return c.timeInMillis
                    c.add(Calendar.DAY_OF_YEAR, 1)
                }
                null
            }
            Repeat.Monthly, Repeat.Yearly -> {
                val step = if (r.repeat == Repeat.Monthly) 1 else 12
                val day = a.get(Calendar.DAY_OF_MONTH)
                var k = 0
                if (after > r.anchor) {
                    val ca = cal(after)
                    k = ((ca.get(Calendar.YEAR) - a.get(Calendar.YEAR)) * 12 + ca.get(Calendar.MONTH) - a.get(Calendar.MONTH)) / step * step - step
                    if (k < 0) k = 0
                }
                repeat(40) {
                    val c = cal(r.anchor)
                    c.set(Calendar.DAY_OF_MONTH, 1)
                    c.add(Calendar.MONTH, k)
                    c.set(Calendar.DAY_OF_MONTH, minOf(day, c.getActualMaximum(Calendar.DAY_OF_MONTH)))
                    if (c.timeInMillis > after) return c.timeInMillis
                    k += step
                }
                null
            }
            Repeat.None -> null
        }
    }

    /** Plain words for the repeat, e.g. "Every Mon, Wed", "Every month on the 31st", "Every year on 12 Mar". */
    fun describe(r: Reminder): String {
        val a = cal(r.anchor)
        return when (r.repeat) {
            Repeat.None -> "Once"
            Repeat.Daily -> "Every day"
            Repeat.Weekly -> {
                val mask = if (r.weekdays == 0) bit(a.get(Calendar.DAY_OF_WEEK)) else r.weekdays
                if (mask == 0x1F) "Every weekday" else if (mask == 0x60) "Every weekend"
                else if (mask == 0x7F) "Every day" else "Every " + WeekdayShort.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.joinToString(", ")
            }
            Repeat.Monthly -> "Every month on the " + ordinal(a.get(Calendar.DAY_OF_MONTH))
            Repeat.Yearly -> "Every year on " + SimpleDateFormat("d MMM", Locale.getDefault()).format(a.time)
        }
    }

    fun ordinal(n: Int) = "$n" + if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
}

val WeekdayShort = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/** "Today", "Tomorrow", "Fri 12 Mar" or "12 Mar 2028", plus the time unless it is all day. */
fun whenText(ms: Long, allDay: Boolean, now: Long = System.currentTimeMillis()): String {
    val c = Calendar.getInstance().apply { timeInMillis = ms }
    val t = Calendar.getInstance().apply { timeInMillis = now }
    val dayDiff = run {
        val a = Calendar.getInstance().apply { timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }
        val b = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }
        Math.round((a.timeInMillis - b.timeInMillis) / 86_400_000.0).toInt()
    }
    val day = when {
        dayDiff == 0 -> "Today"
        dayDiff == 1 -> "Tomorrow"
        dayDiff == -1 -> "Yesterday"
        dayDiff in 2..6 -> SimpleDateFormat("EEEE", Locale.getDefault()).format(c.time)
        c.get(Calendar.YEAR) == t.get(Calendar.YEAR) -> SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(c.time)
        else -> SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(c.time)
    }
    return if (allDay) day else "$day, " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(c.time)
}

// ---------- suggestions ----------

/** A ready-made choice of when: shown as a chip, applied in one tap and then fine-tuned if needed. */
data class WhenChoice(
    val label: String, val at: Long, val allDay: Boolean = false, val repeat: Repeat = Repeat.None,
    val weekdays: Int = 0, val category: RCategory? = null, val detected: Boolean = false,
)

object Suggest {
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val days = listOf("monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday")

    private fun cal(now: Long) = Calendar.getInstance().apply { timeInMillis = now; set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    private fun at(c: Calendar, h: Int, m: Int = 0) = (c.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m) }

    /** Quick picks that suit the time of day, with anything recognised in [title] first. */
    fun choices(title: String, now: Long = System.currentTimeMillis()): List<WhenChoice> {
        val out = ArrayList<WhenChoice>()
        parse(title, now)?.let { out.add(it) }
        val c = cal(now)
        val hour = c.get(Calendar.HOUR_OF_DAY)
        val inHour = (c.clone() as Calendar).apply { add(Calendar.HOUR_OF_DAY, 1); set(Calendar.MINUTE, if (get(Calendar.MINUTE) < 30) 0 else 30); if (timeInMillis <= now + 30 * 60_000) add(Calendar.MINUTE, 30) }
        out.add(WhenChoice("In 1 hour", inHour.timeInMillis))
        if (hour < 17) out.add(WhenChoice("This evening", at(c, 18).timeInMillis))
        else if (hour < 20) out.add(WhenChoice("Tonight", at(c, 21).timeInMillis))
        val tomorrow = at(c, 9).apply { add(Calendar.DAY_OF_YEAR, 1) }
        out.add(WhenChoice("Tomorrow morning", tomorrow.timeInMillis))
        val dow = c.get(Calendar.DAY_OF_WEEK)
        if (dow != Calendar.SATURDAY && dow != Calendar.SUNDAY) {
            val sat = at(c, 10).apply { while (get(Calendar.DAY_OF_WEEK) != Calendar.SATURDAY) add(Calendar.DAY_OF_YEAR, 1) }
            out.add(WhenChoice("This weekend", sat.timeInMillis))
        }
        val mon = at(c, 9).apply { add(Calendar.DAY_OF_YEAR, 1); while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) add(Calendar.DAY_OF_YEAR, 1) }
        out.add(WhenChoice("Next week", mon.timeInMillis))
        val month = at(c, 9).apply { add(Calendar.MONTH, 1) }
        out.add(WhenChoice("In a month", month.timeInMillis))
        return out.distinctBy { it.at to it.repeat }
    }

    /**
     * Reads when and how often from plain words, e.g. "Call mum tomorrow at 5pm", "Pay rent every month on the 1st",
     * "Ada's birthday 12 March", "gym every mon wed fri 6:30am", "in 20 minutes".
     */
    fun parse(title: String, now: Long = System.currentTimeMillis()): WhenChoice? {
        val s = " " + title.lowercase(Locale.ROOT).replace(Regex("[,.!?]"), " ").replace(Regex("\\s+"), " ") + " "
        if (s.isBlank()) return null
        var category: RCategory? = null
        var repeat = Repeat.None
        var weekdays = 0
        when {
            Regex("\\b(birthday|bday|b-day)\\b").containsMatchIn(s) -> { category = RCategory.Birthday; repeat = Repeat.Yearly }
            Regex("\\banniversary\\b").containsMatchIn(s) -> { category = RCategory.Anniversary; repeat = Repeat.Yearly }
            Regex("\\b(rent|bill|bills|pay|payment|subscription|invoice|loan|electricity|dstv|data)\\b").containsMatchIn(s) -> category = RCategory.Bills
            Regex("\\b(doctor|dentist|hospital|clinic|meds|medicine|pill|pills|drug|drugs|checkup|gym|workout)\\b").containsMatchIn(s) -> category = RCategory.Health
            Regex("\\b(meeting|standup|deadline|interview|client|report|presentation|work|office|call with)\\b").containsMatchIn(s) -> category = RCategory.Work
        }
        if (Regex("\\b(every ?day|daily)\\b").containsMatchIn(s)) repeat = Repeat.Daily
        if (Regex("\\b(every week|weekly)\\b").containsMatchIn(s)) repeat = Repeat.Weekly
        if (Regex("\\b(every month|monthly)\\b").containsMatchIn(s)) repeat = Repeat.Monthly
        if (Regex("\\b(every year|yearly|annually)\\b").containsMatchIn(s)) repeat = Repeat.Yearly
        if (Regex("\\bevery weekday\\b").containsMatchIn(s)) { repeat = Repeat.Weekly; weekdays = 0x1F }
        if (Regex("\\bevery weekend\\b").containsMatchIn(s)) { repeat = Repeat.Weekly; weekdays = 0x60 }

        val c = cal(now)
        var date: Calendar? = null
        var hour = -1
        var minute = 0
        var relative = false

        // in N minutes / hours / days / weeks / months
        Regex("\\bin (\\d+|a|an|one|two|three|half an?) ?(min|mins|minute|minutes|hr|hrs|hour|hours|day|days|week|weeks|month|months)\\b").find(s)?.let { m ->
            val nText = m.groupValues[1]
            val n = when (nText) { "a", "an", "one" -> 1; "two" -> 2; "three" -> 3; "half a", "half an" -> 0; else -> nText.toInt() }
            val d = cal(now)
            when (m.groupValues[2].first()) {
                'm' -> if (m.groupValues[2].startsWith("mo")) d.add(Calendar.MONTH, n) else d.add(Calendar.MINUTE, n)
                'h' -> if (nText.startsWith("half")) d.add(Calendar.MINUTE, 30) else d.add(Calendar.HOUR_OF_DAY, n)
                'd' -> d.add(Calendar.DAY_OF_YEAR, n)
                'w' -> d.add(Calendar.WEEK_OF_YEAR, n)
            }
            date = d; hour = d.get(Calendar.HOUR_OF_DAY); minute = d.get(Calendar.MINUTE); relative = true
        }

        if (!relative) {
            // time: 5pm, 5:30 pm, 17:30, at 5, noon, midnight, morning…
            Regex("\\b(\\d{1,2})(?::|\\.)(\\d{2}) ?(am|pm|a m|p m)?\\b").find(s)?.let { m ->
                hour = m.groupValues[1].toInt(); minute = m.groupValues[2].toInt()
                val ap = m.groupValues[3].replace(" ", "")
                if (ap == "pm" && hour < 12) hour += 12
                if (ap == "am" && hour == 12) hour = 0
            } ?: Regex("\\b(\\d{1,2}) ?(am|pm)\\b").find(s)?.let { m ->
                hour = m.groupValues[1].toInt()
                if (m.groupValues[2] == "pm" && hour < 12) hour += 12
                if (m.groupValues[2] == "am" && hour == 12) hour = 0
            } ?: Regex("\\b(?:at|by|@) ?(\\d{1,2})\\b(?! ?(?:st|nd|rd|th|jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec))").find(s)?.let { m ->
                hour = m.groupValues[1].toInt()
                if (hour in 1..6) hour += 12 // "at 5" in everyday speech means 5 pm
            }
            if (hour == -1) when {
                " noon " in s || " midday " in s -> hour = 12
                " midnight " in s -> hour = 0
                " morning " in s -> hour = 9
                " afternoon " in s -> hour = 15
                " evening " in s -> hour = 18
                " tonight " in s || " night " in s -> hour = 21
            }
            if (hour !in 0..23) hour = -1
            if (minute !in 0..59) minute = 0

            // dates
            when {
                " today " in s || " tonight " in s -> date = cal(now)
                Regex("\\b(tomorrow|tmrw|tmr)\\b").containsMatchIn(s) -> date = cal(now).apply { add(Calendar.DAY_OF_YEAR, 1) }
                Regex("\\bday after tomorrow\\b").containsMatchIn(s) -> date = cal(now).apply { add(Calendar.DAY_OF_YEAR, 2) }
                Regex("\\bnext week\\b").containsMatchIn(s) -> date = cal(now).apply { add(Calendar.DAY_OF_YEAR, 1); while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) add(Calendar.DAY_OF_YEAR, 1) }
                Regex("\\b(this )?weekend\\b").containsMatchIn(s) && repeat != Repeat.Weekly -> date = cal(now).apply { while (get(Calendar.DAY_OF_WEEK) != Calendar.SATURDAY) add(Calendar.DAY_OF_YEAR, 1) }
                Regex("\\bnext month\\b").containsMatchIn(s) -> date = cal(now).apply { add(Calendar.MONTH, 1); set(Calendar.DAY_OF_MONTH, 1) }
            }
            // 12 March, 12th of March, March 12, Mar 12th (+ optional year)
            val mon = "(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*"
            (Regex("\\b(\\d{1,2})(?:st|nd|rd|th)?(?: of)? $mon(?: (\\d{4}))?\\b").find(s)?.let { m -> Triple(m.groupValues[1].toInt(), months.indexOf(m.groupValues[2]), m.groupValues[3].toIntOrNull()) }
                ?: Regex("\\b$mon (\\d{1,2})(?:st|nd|rd|th)?(?: (\\d{4}))?\\b").find(s)?.let { m -> Triple(m.groupValues[2].toInt(), months.indexOf(m.groupValues[1]), m.groupValues[3].toIntOrNull()) }
                // 12/03 or 12/03/2027: day first, as written in Nigeria and the UK
                ?: Regex("\\b(\\d{1,2})/(\\d{1,2})(?:/(\\d{2,4}))?\\b").find(s)?.let { m -> Triple(m.groupValues[1].toInt(), m.groupValues[2].toInt() - 1, m.groupValues[3].toIntOrNull()?.let { if (it < 100) 2000 + it else it }) }
                    ?.takeIf { it.second in 0..11 }
                ?: Regex("\\b(\\d{4})-(\\d{1,2})-(\\d{1,2})\\b").find(s)?.let { m -> Triple(m.groupValues[3].toInt(), m.groupValues[2].toInt() - 1, m.groupValues[1].toInt()) })
                ?.let { (d, mo, y) ->
                    if (d in 1..31 && mo in 0..11) {
                        val dc = cal(now).apply { set(Calendar.DAY_OF_MONTH, 1); set(Calendar.MONTH, mo); if (y != null) set(Calendar.YEAR, y) }
                        dc.set(Calendar.DAY_OF_MONTH, minOf(d, dc.getActualMaximum(Calendar.DAY_OF_MONTH)))
                        // A date with no year that has already passed this year means next year.
                        if (y == null && at(dc, 23, 59).timeInMillis < now) dc.add(Calendar.YEAR, 1)
                        date = dc
                    }
                }
            // "on the 1st" (monthly), "every 15th"
            if (date == null) Regex("\\b(?:on the|every|the) (\\d{1,2})(?:st|nd|rd|th)\\b").find(s)?.let { m ->
                val d = m.groupValues[1].toInt()
                if (d in 1..31) {
                    val dc = cal(now).apply { set(Calendar.DAY_OF_MONTH, minOf(d, getActualMaximum(Calendar.DAY_OF_MONTH))) }
                    if (at(dc, 23, 59).timeInMillis < now) { dc.set(Calendar.DAY_OF_MONTH, 1); dc.add(Calendar.MONTH, 1); dc.set(Calendar.DAY_OF_MONTH, minOf(d, dc.getActualMaximum(Calendar.DAY_OF_MONTH))) }
                    date = dc
                    if (repeat == Repeat.None && s.contains("every")) repeat = Repeat.Monthly
                }
            }
            // weekdays: "friday", "next fri", "every mon wed fri"
            val found = days.indices.filter { i -> Regex("\\b(${days[i]}|${days[i].take(3)})s?\\b").containsMatchIn(s) }
            if (found.isNotEmpty()) {
                if (Regex("\\b(every|each|on)\\b").containsMatchIn(s) && (repeat == Repeat.Weekly || s.contains("every") || s.contains("each"))) {
                    repeat = Repeat.Weekly
                    weekdays = found.fold(0) { acc, i -> acc or (1 shl i) }
                }
                if (date == null) {
                    val target = found.first()
                    val dc = cal(now).apply { add(Calendar.DAY_OF_YEAR, 1) }
                    while ((dc.get(Calendar.DAY_OF_WEEK) + 5) % 7 != target) dc.add(Calendar.DAY_OF_YEAR, 1)
                    if (Regex("\\bnext ${days[target].take(3)}").containsMatchIn(s) && (dc.timeInMillis - now) < 3 * 86_400_000L) dc.add(Calendar.DAY_OF_YEAR, 7)
                    date = dc
                }
            }
        }

        if (date == null && hour == -1 && repeat == Repeat.None) return null
        val allDay = !relative && hour == -1 && (category == RCategory.Birthday || category == RCategory.Anniversary)
        val d = date ?: cal(now)
        if (!relative) {
            val h = if (hour >= 0) hour else 9
            d.set(Calendar.HOUR_OF_DAY, h); d.set(Calendar.MINUTE, if (hour >= 0) minute else 0)
            // A time with no date that has already gone today means tomorrow.
            if (date == null && d.timeInMillis <= now) d.add(Calendar.DAY_OF_YEAR, 1)
            if (date != null && d.timeInMillis <= now && repeat == Repeat.None && !allDay) {
                if (hour == -1) d.timeInMillis = now + 60 * 60_000L else d.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        val r = Reminder(anchor = d.timeInMillis, allDay = allDay, repeat = repeat, weekdays = weekdays)
        val label = whenText(d.timeInMillis, allDay, now) + if (repeat != Repeat.None) " · " + Recur.describe(r) else ""
        return WhenChoice(label, d.timeInMillis, allDay, repeat, weekdays, category, detected = true)
    }
}

// ---------- storage ----------

object Reminders {
    var all by mutableStateOf(listOf<Reminder>())
        private set
    private var file: File? = null
    private var appCtx: Context? = null
    /** Set when something changed here that Drive has not seen yet. */
    @Volatile var dirty = false

    fun init(ctx: Context) {
        if (file != null) return
        appCtx = ctx.applicationContext
        file = File(ctx.filesDir, "reminders.json")
        all = read()
        dirty = ctx.getSharedPreferences("reminders", Context.MODE_PRIVATE).getBoolean("dirty", false)
    }

    private fun read(): List<Reminder> = try {
        val f = file ?: return emptyList()
        if (!f.exists()) emptyList() else JSONArray(f.readText()).let { a -> (0 until a.length()).map { Reminder.fromJson(a.getJSONObject(it)) } }
    } catch (_: Exception) { emptyList() }

    private fun write(list: List<Reminder>) {
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        file?.let { f -> val tmp = File(f.parentFile, "reminders.json.tmp"); tmp.writeText(arr.toString()); tmp.renameTo(f) }
    }

    val live get() = all.filter { !it.deleted }

    fun get(id: String) = all.firstOrNull { it.id == id && !it.deleted }

    @Synchronized
    fun save(r: Reminder) {
        val stamped = r.copy(updated = System.currentTimeMillis())
        val list = all.filter { it.id != r.id } + stamped
        all = list; write(list); markDirty(); changed()
    }

    fun delete(id: String) { get(id)?.let { save(it.copy(deleted = true, pinned = false)) } }

    /** Ticks off the current occurrence: a one-off goes to Completed, a repeating one moves on to its next time. */
    fun complete(id: String, occurrence: Long? = null) {
        val r = get(id) ?: return
        val now = System.currentTimeMillis()
        val through = occurrence ?: (r.next(now - 1) ?: r.anchor).let { if (r.repeat == Repeat.None) r.anchor else it }
        save(r.copy(doneThrough = maxOf(r.doneThrough, through)))
    }

    fun restore(id: String) {
        val r = get(id) ?: return
        save(r.copy(doneThrough = 0))
    }

    fun togglePin(id: String) { get(id)?.let { save(it.copy(pinned = !it.pinned)) } }

    private fun markDirty() {
        dirty = true
        appCtx?.getSharedPreferences("reminders", Context.MODE_PRIVATE)?.edit()?.putBoolean("dirty", true)?.apply()
    }

    /** Merges the copy from Drive: the newer edit of each reminder wins. Returns the merged list for upload. */
    @Synchronized
    fun mergeRemote(remote: List<Reminder>): List<Reminder> {
        val map = LinkedHashMap<String, Reminder>()
        all.forEach { map[it.id] = it }
        var changedLocal = false
        remote.forEach { r -> val l = map[r.id]; if (l == null || r.updated > l.updated) { map[r.id] = r; changedLocal = true } }
        // Deleted reminders are forgotten 60 days after deletion, once every device has had a chance to see it.
        val cutoff = System.currentTimeMillis() - 60L * 86_400_000L
        val merged = map.values.filter { !(it.deleted && it.updated < cutoff) }
        if (changedLocal || merged.size != all.size) { all = merged; write(merged); changed() }
        return merged
    }

    fun clearDirty() {
        dirty = false
        appCtx?.getSharedPreferences("reminders", Context.MODE_PRIVATE)?.edit()?.putBoolean("dirty", false)?.apply()
    }

    private fun changed() {
        val ctx = appCtx ?: return
        ReminderAlarms.scheduleAll(ctx)
        RemindersWidget.refresh(ctx)
        Sync.kick()
    }
}

// ---------- alarms and notifications ----------

object ReminderAlarms {
    const val CHANNEL = "reminders"
    const val FIRE = "app.notes.REMINDER_FIRE"
    const val DONE = "app.notes.REMINDER_DONE"
    const val SNOOZE = "app.notes.REMINDER_SNOOZE"
    const val EARLY = "app.notes.REMINDER_EARLY"
    const val NAG = "app.notes.REMINDER_NAG"
    const val SUMMARY = "app.notes.REMINDER_SUMMARY"
    private const val SUMMARY_CODE = 777_000

    private fun pending(ctx: Context, id: String, action: String, at: Long, code: Int = id.hashCode()) =
        PendingIntent.getBroadcast(
            ctx, code,
            Intent(ctx, ReminderReceiver::class.java).setAction(action).putExtra("id", id).putExtra("at", at),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun set(ctx: Context, at: Long, pi: PendingIntent) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        try {
            if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** Sets one alarm for each reminder's next time and clears alarms for reminders that no longer need one. */
    fun scheduleAll(ctx: Context) {
        Reminders.init(ctx)
        val am = ctx.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        Reminders.all.forEach { r ->
            val next = if (r.deleted) null else r.next(now)
            if (next == null) am.cancel(pending(ctx, r.id, FIRE, 0))
            else set(ctx, alarmTime(r, next), pending(ctx, r.id, FIRE, next))
            // The early heads-up, e.g. a day before a birthday.
            val lead = r.earlyMinutes()
            val earlyAt = if (next == null || lead <= 0) 0L else alarmTime(r, next) - lead * 60_000L
            if (earlyAt > now) set(ctx, earlyAt, pending(ctx, r.id, EARLY, next!!, r.id.hashCode() + 5))
            else am.cancel(pending(ctx, r.id, EARLY, 0, r.id.hashCode() + 5))
        }
        // The morning summary.
        val summaryPi = android.app.PendingIntent.getBroadcast(
            ctx, SUMMARY_CODE, Intent(ctx, ReminderReceiver::class.java).setAction(SUMMARY),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val morning = MorningSummary.nextAt(ctx, now)
        if (morning != null) set(ctx, morning, summaryPi) else am.cancel(summaryPi)
    }

    /** All-day reminders ring at 9 am on the day. */
    fun alarmTime(r: Reminder, occurrence: Long): Long =
        if (!r.allDay) occurrence else Calendar.getInstance().apply { timeInMillis = occurrence; set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis

    fun snooze(ctx: Context, id: String, at: Long, minutes: Int = 10) = snoozeUntil(ctx, id, at, System.currentTimeMillis() + minutes * 60_000L)

    /** Rings again at [until]; any repeat-until-done alerts wait for that. */
    fun snoozeUntil(ctx: Context, id: String, at: Long, until: Long) {
        ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx, id, NAG, at, id.hashCode() + 8))
        set(ctx, until, pending(ctx, id, FIRE, at, id.hashCode() + 1))
    }

    /** For repeat-until-done reminders: rings again after the reminder's interval unless it is done by then. */
    fun scheduleNag(ctx: Context, r: Reminder, at: Long, count: Int) {
        if (r.nag <= 0 || count > 24) return
        val pi = PendingIntent.getBroadcast(
            ctx, r.id.hashCode() + 8,
            Intent(ctx, ReminderReceiver::class.java).setAction(NAG).putExtra("id", r.id).putExtra("at", at).putExtra("count", count),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        set(ctx, System.currentTimeMillis() + r.nag * 60_000L, pi)
    }

    /** Opens the reminder's note when it has one, otherwise the Reminders screen. */
    private fun openIntent(ctx: Context, r: Reminder, code: Int): PendingIntent {
        val screen = if (r.noteId.isNotEmpty() && Store.get(r.noteId) != null) "note:${r.noteId}" else "reminders"
        return PendingIntent.getActivity(
            ctx, code,
            Intent(ctx, MainActivity::class.java).putExtra("screen", screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Alerts when a reminder is due"
                enableVibration(true)
            })
        }
    }

    /** The heads-up before a reminder: its title, and how far off it is ("Tomorrow"). */
    fun notifyEarly(ctx: Context, r: Reminder, at: Long) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ensureChannel(ctx)
        val open = openIntent(ctx, r, r.id.hashCode() + 6)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_bell)
            .setColor(r.category.color.toArgb())
            .setContentTitle(r.title.ifBlank { "Reminder" })
            .setContentText(Reminder.leadText(r.earlyMinutes(), r.allDay, at))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(r.id.hashCode() + 7, n)
    }

    fun notify(ctx: Context, r: Reminder, at: Long) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ensureChannel(ctx)
        val open = openIntent(ctx, r, r.id.hashCode() + 2)
        val later = PendingIntent.getActivity(
            ctx, r.id.hashCode() + 9,
            Intent(ctx, SnoozeActivity::class.java).putExtra("id", r.id).putExtra("at", at).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val sub = buildList {
            add(if (r.allDay) "Today" else SimpleDateFormat("h:mm a", Locale.getDefault()).format(java.util.Date(at)))
            if (r.repeat != Repeat.None) add(Recur.describe(r))
            add(r.category.label)
        }.joinToString(" · ")
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify_bell)
            .setColor(r.category.color.toArgb())
            .setContentTitle(r.title.ifBlank { "Reminder" })
            .setContentText(if (r.details.isNotBlank()) r.details else sub)
            .setSubText(if (r.details.isNotBlank()) sub else null)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (r.details.isNotBlank()) r.details + "\n" + sub else sub))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "Done", pending(ctx, r.id, DONE, at, r.id.hashCode() + 3))
            .addAction(0, "10 min", pending(ctx, r.id, SNOOZE, at, r.id.hashCode() + 4))
            .addAction(0, "Later\u2026", later)
            .build()
        ctx.getSystemService(NotificationManager::class.java).notify(r.id.hashCode(), n)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Reminders.init(ctx)
        val id = intent.getStringExtra("id")
        val at = intent.getLongExtra("at", System.currentTimeMillis())
        val nm = ctx.getSystemService(NotificationManager::class.java)
        when (intent.action) {
            ReminderAlarms.EARLY -> {
                val r = id?.let { Reminders.get(it) } ?: return
                if (r.deleted || at <= r.doneThrough) return
                ReminderAlarms.notifyEarly(ctx, r, at)
            }
            ReminderAlarms.FIRE -> {
                val r = id?.let { Reminders.get(it) } ?: return
                if (at <= r.doneThrough) return
                ReminderAlarms.notify(ctx, r, at)
                ReminderAlarms.scheduleNag(ctx, r, at, 1)
                // Repeating reminders move straight on to their next time.
                ReminderAlarms.scheduleAll(ctx)
                RemindersWidget.refresh(ctx)
            }
            ReminderAlarms.NAG -> {
                val r = id?.let { Reminders.get(it) } ?: return
                if (r.deleted || at <= r.doneThrough) return
                ReminderAlarms.notify(ctx, r, at)
                ReminderAlarms.scheduleNag(ctx, r, at, intent.getIntExtra("count", 1) + 1)
            }
            ReminderAlarms.SUMMARY -> {
                MorningSummary.post(ctx)
                ReminderAlarms.scheduleAll(ctx)
            }
            ReminderAlarms.DONE -> {
                id ?: return
                nm.cancel(id.hashCode())
                Reminders.complete(id, at)
            }
            ReminderAlarms.SNOOZE -> {
                id ?: return
                nm.cancel(id.hashCode())
                ReminderAlarms.snooze(ctx, id, at)
            }
            else -> { ReminderAlarms.scheduleAll(ctx); RemindersWidget.refresh(ctx) } // boot, update, clock or time zone change
        }
    }
}
