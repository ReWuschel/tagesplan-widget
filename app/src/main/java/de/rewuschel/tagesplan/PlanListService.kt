package de.rewuschel.tagesplan

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService

class PlanListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Factory(applicationContext)

    private class Factory(private val ctx: Context) : RemoteViewsFactory {
        private var view = DayView("", emptyList(), 0)

        override fun onCreate() {}
        override fun onDestroy() {}
        override fun onDataSetChanged() { view = DayView.load(ctx) }
        override fun getCount() = view.entries.size
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false

        override fun getViewAt(position: Int): RemoteViews {
            val e = view.entries[position]
            val v = RemoteViews(ctx.packageName, R.layout.widget_item)
            Rows.bind(v, e, view.state(position), position)
            v.setOnClickFillInIntent(R.id.row, Intent())
            return v
        }
    }
}

/** Row styling shared by the widget list. Mirrors the portal: striped gray rows, yellow marks. */
object Rows {
    private const val INK = 0x111827
    private const val SUB = 0x4B5563

    fun bind(v: RemoteViews, e: Entry, state: RowState, position: Int) {
        v.setTextViewText(R.id.time, e.start.ifEmpty { "–" })
        v.setTextViewText(R.id.time_end, e.end)
        v.setViewVisibility(R.id.time_end, if (e.end.isEmpty()) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.what, e.title)
        val sub = listOf(e.place, e.note).filter { it.isNotBlank() }.joinToString(" · ")
        v.setTextViewText(R.id.where, sub)
        v.setViewVisibility(R.id.where, if (sub.isEmpty()) View.GONE else View.VISIBLE)

        val marked = state == RowState.NOW || state == RowState.NEXT
        v.setInt(
            R.id.row, "setBackgroundColor",
            when {
                marked -> 0xFFFFF4C2.toInt()
                position % 2 == 0 -> 0xFFF9FAFB.toInt()
                else -> 0xFFF3F4F6.toInt()
            }
        )
        v.setViewVisibility(R.id.mark, if (marked) View.VISIBLE else View.INVISIBLE)
        v.setTextViewText(R.id.tag, if (state == RowState.NOW) "JETZT" else "ALS NÄCHSTES")
        v.setViewVisibility(R.id.tag, if (marked) View.VISIBLE else View.GONE)

        val alpha = if (state == RowState.DONE) 0x73 else 0xFF
        v.setTextColor(R.id.what, (alpha shl 24) or INK)
        v.setTextColor(R.id.time, (alpha shl 24) or INK)
        v.setTextColor(R.id.time_end, (alpha shl 24) or SUB)
        v.setTextColor(R.id.where, (alpha shl 24) or SUB)
    }
}
