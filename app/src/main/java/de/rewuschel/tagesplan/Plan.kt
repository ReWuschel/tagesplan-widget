package de.rewuschel.tagesplan

import org.json.JSONArray
import org.json.JSONObject

/** One appointment in the day plan, normalized for the widget. */
data class Entry(
    val date: String,   // yyyy-MM-dd
    val start: String,  // HH:mm
    val end: String,    // HH:mm or ""
    val title: String,
    val place: String,
    val note: String,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("date", date).put("start", start).put("end", end)
        .put("title", title).put("place", place).put("note", note)

    companion object {
        fun fromJson(o: JSONObject) = Entry(
            o.optString("date"), o.optString("start"), o.optString("end"),
            o.optString("title"), o.optString("place"), o.optString("note"),
        )
    }
}

/** What changed between the cached plan and a fresh fetch. */
data class PlanChange(
    val newDays: List<String>,
    val changedDays: List<String>,
    val added: List<Entry> = emptyList(),
    val removed: List<Entry> = emptyList(),
) {
    fun any() = newDays.isNotEmpty() || changedDays.isNotEmpty()
}

object Plan {
    fun encode(list: List<Entry>): String = JSONArray().apply { list.forEach { put(it.toJson()) } }.toString()

    fun decode(json: String?): List<Entry> {
        if (json.isNullOrEmpty()) return emptyList()
        val arr = JSONArray(json)
        return (0 until arr.length()).map { Entry.fromJson(arr.getJSONObject(it)) }
    }

    fun parse(page: JSONObject): List<Entry> = PlanParser.parse(page)

    /**
     * The portal returns only one day at a time. Keep earlier fetched days
     * (from today on) and replace each day the fresh fetch contains.
     */
    fun merge(old: List<Entry>, fresh: List<Entry>, today: String, todayEmpty: Boolean = false): List<Entry> {
        // An empty answer from the plan page means today has no (more) appointments.
        val freshDays = fresh.map { it.date }.toSet() + (if (todayEmpty && fresh.isEmpty()) setOf(today) else emptySet())
        return (old.filter { it.date >= today && it.date !in freshDays } + fresh)
            .sortedWith(compareBy({ it.date }, { it.start }))
    }

    private val order = compareBy<Entry>({ it.start }, { it.end }, { it.title }, { it.place }, { it.note })

    /**
     * Days that are new or changed, from today on. Pass the merged plan as
     * [now], so a day that vanished (all appointments cancelled) counts as
     * changed. Entries with a hidden title do not count.
     */
    fun diff(old: List<Entry>, now: List<Entry>, today: String, hidden: Set<String> = emptySet()): PlanChange {
        val before = old.filter { it.title !in hidden && it.date >= today }.groupBy { it.date }
        val after = now.filter { it.title !in hidden && it.date >= today }.groupBy { it.date }
        val newDays = mutableListOf<String>()
        val changed = mutableListOf<String>()
        val added = mutableListOf<Entry>()
        val removed = mutableListOf<Entry>()
        for (day in (before.keys + after.keys).sorted()) {
            val b = before[day].orEmpty().sortedWith(order)
            val a = after[day].orEmpty().sortedWith(order)
            if (a == b) continue
            if (b.isEmpty()) newDays.add(day) else changed.add(day)
            added += a.filter { it !in b }
            removed += b.filter { it !in a }
        }
        return PlanChange(newDays, changed, added.sortedWith(byTime), removed.sortedWith(byTime))
    }

    private val byTime = compareBy<Entry>({ it.date }, { it.start })
}
