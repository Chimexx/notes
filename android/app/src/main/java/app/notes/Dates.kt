package app.notes

import android.content.Context
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Every date and time the app shows. Follows the phone's language, order of day and month, and 12 or 24 hour clock. */
object Dates {
    var h24 = false
        internal set
    private val patterns = ConcurrentHashMap<String, String>()

    fun init(ctx: Context) { h24 = try { DateFormat.is24HourFormat(ctx) } catch (_: Exception) { false } }

    fun format(skeleton: String, ms: Long): String {
        val loc = Locale.getDefault()
        val p = patterns.getOrPut("$loc/$skeleton") { DateFormat.getBestDateTimePattern(loc, skeleton) }
        return SimpleDateFormat(p, loc).format(Date(ms)).replace('\u202F', ' ')
    }

    /** "5:30 PM" or "17:30". */
    fun time(ms: Long): String = format(if (h24) "Hm" else "hm", ms)
    fun time(hour: Int, minute: Int = 0): String =
        time(Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute) }.timeInMillis)
    fun month(ms: Long): String = format("LLLLyyyy", ms)

    /** Whole days from today: 0 today, 1 tomorrow, -1 yesterday. */
    fun daysFrom(ms: Long, now: Long = System.currentTimeMillis()): Int {
        fun noon(t: Long) = Calendar.getInstance().apply { timeInMillis = t; set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        return Math.round((noon(ms) - noon(now)) / 86_400_000.0).toInt()
    }
    private fun sameYear(a: Long, b: Long) =
        Calendar.getInstance().apply { timeInMillis = a }.get(Calendar.YEAR) == Calendar.getInstance().apply { timeInMillis = b }.get(Calendar.YEAR)

    /** "Today", "Tomorrow", "Friday", "Fri, 2 Jan", or with the year when it is another one. */
    fun day(ms: Long, now: Long = System.currentTimeMillis()): String = when (daysFrom(ms, now)) {
        0 -> "Today"
        1 -> "Tomorrow"
        -1 -> "Yesterday"
        in 2..6 -> format("EEEE", ms)
        else -> format(if (sameYear(ms, now)) "EEEdMMM" else "EEEdMMMyyyy", ms)
    }
    fun dayTime(ms: Long, now: Long = System.currentTimeMillis()): String = day(ms, now) + ", " + time(ms)

    /** Under a note's card: the time today, then "Yesterday", then the date. */
    fun stamp(ms: Long, now: Long = System.currentTimeMillis()): String = when (daysFrom(ms, now)) {
        0 -> time(ms)
        -1 -> "Yesterday"
        else -> format(if (sameYear(ms, now)) "dMMM" else "dMMMyyyy", ms)
    }
    fun full(ms: Long): String = format("EEEdMMMyyyy", ms) + ", " + time(ms)
}
