package app.notes

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.widget.RemoteViews
import android.widget.RemoteViewsService

/** "Take a quick note": opens the quick note overlay over whatever is on screen. */
class QuickWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        for (id in ids) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_quick)
            val open = Intent(ctx, QuickNoteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            v.setOnClickPendingIntent(R.id.quick_root, PendingIntent.getActivity(ctx, 1, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            mgr.updateAppWidget(id, v)
        }
    }
}

data class CheckItem(val line: Int, val done: Boolean, val text: String)

private val checkRe = Regex("^(\\s*[-*] \\[)( |x|X)(\\] )(.*)$")

/** A checklist from one note on the home screen. Items tick without opening the app. */
class ChecklistWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        for (id in ids) mgr.updateAppWidget(id, build(ctx, id))
        mgr.notifyAppWidgetViewDataChanged(ids, R.id.list)
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action == ACTION_TOGGLE) {
            Store.init(ctx)
            Sync.init(ctx)
            val note = Store.get(intent.getStringExtra("note") ?: return) ?: return
            val line = intent.getIntExtra("line", -1)
            val lines = note.body.split("\n").toMutableList()
            val m = lines.getOrNull(line)?.let { checkRe.find(it) } ?: return
            lines[line] = m.groupValues[1] + (if (m.groupValues[2] == " ") "x" else " ") + m.groupValues[3] + m.groupValues[4]
            Store.update(note.copy(body = lines.joinToString("\n")))
            refresh(ctx)
        }
    }

    companion object {
        const val ACTION_TOGGLE = "app.notes.TOGGLE_CHECK"

        private fun prefs(ctx: Context) = ctx.getSharedPreferences("widget", Context.MODE_PRIVATE)

        fun pin(ctx: Context, noteId: String) { prefs(ctx).edit().putString("note", noteId).apply(); refresh(ctx) }

        fun items(note: Note): List<CheckItem> =
            note.body.split("\n").mapIndexedNotNull { i, l -> checkRe.find(l)?.let { CheckItem(i, it.groupValues[2] != " ", it.groupValues[4]) } }

        /** The pinned note, or the latest unlocked note that has a checklist. */
        fun target(ctx: Context): Note? {
            Store.init(ctx)
            val pinned = prefs(ctx).getString("note", null)?.let { Store.get(it) }
            if (pinned != null && pinned.trashedAt == null && !Gate.isLocked(pinned) && items(pinned).isNotEmpty()) return pinned
            return Store.notes.firstOrNull { it.trashedAt == null && !Gate.isLocked(it) && items(it).isNotEmpty() }
        }

        fun refresh(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, ChecklistWidget::class.java))
            for (id in ids) mgr.updateAppWidget(id, build(ctx, id))
            mgr.notifyAppWidgetViewDataChanged(ids, R.id.list)
        }

        fun build(ctx: Context, widgetId: Int): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.widget_checklist)
            val note = target(ctx)
            val list = note?.let { items(it) } ?: emptyList()
            v.setTextViewText(R.id.title, note?.title?.ifBlank { "Checklist" } ?: "Checklist")
            v.setTextViewText(R.id.count, if (list.isEmpty()) "" else "${list.count { it.done }} of ${list.size}")
            v.setViewVisibility(R.id.empty, if (list.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE)
            val svc = Intent(ctx, ChecklistService::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
            }
            v.setRemoteAdapter(R.id.list, svc)
            val tick = Intent(ctx, ChecklistWidget::class.java).setAction(ACTION_TOGGLE)
            v.setPendingIntentTemplate(R.id.list, PendingIntent.getBroadcast(ctx, 2, tick, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            val open = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            v.setOnClickPendingIntent(R.id.head, PendingIntent.getActivity(ctx, 3, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            return v
        }
    }
}

class ChecklistService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Factory(applicationContext)

    private class Factory(val ctx: Context) : RemoteViewsFactory {
        var noteId = ""
        var list: List<CheckItem> = emptyList()

        override fun onCreate() {}
        override fun onDataSetChanged() {
            val n = ChecklistWidget.target(ctx)
            noteId = n?.id ?: ""
            list = n?.let { ChecklistWidget.items(it) } ?: emptyList()
        }
        override fun onDestroy() {}
        override fun getCount() = list.size
        override fun getViewAt(i: Int): RemoteViews {
            val c = list[i]
            val v = RemoteViews(ctx.packageName, R.layout.widget_check_item)
            v.setImageViewResource(R.id.box, if (c.done) R.drawable.ic_box_on else R.drawable.ic_box_off)
            v.setTextViewText(R.id.text, c.text)
            v.setTextColor(R.id.text, if (c.done) Color.parseColor("#586273") else Color.parseColor("#1C2430"))
            v.setInt(R.id.text, "setPaintFlags", if (c.done) Paint.STRIKE_THRU_TEXT_FLAG or Paint.ANTI_ALIAS_FLAG else Paint.ANTI_ALIAS_FLAG)
            v.setOnClickFillInIntent(R.id.item_root, Intent().putExtra("note", noteId).putExtra("line", c.line))
            return v
        }
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(i: Int) = i.toLong()
        override fun hasStableIds() = true
    }
}
