package de.rewuschel.tagesplan

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pulls appointments out of the Inertia page props. Walks the whole tree and
 * picks objects that carry a start time and a title-like field, so small
 * changes in the portal's data shape do not break the widget.
 */
object PlanParser {
    private val dateRe = Regex("""(\d{4})-(\d{2})-(\d{2})""")
    private val deDateRe = Regex("""(\d{2})\.(\d{2})\.(\d{4})""")
    private val timeRe = Regex("""(?<!\d)(\d{1,2}):(\d{2})""")

    private val startKeys = listOf("start", "beginn", "begin", "von", "start_at", "starts_at", "start_time", "uhrzeit_von", "zeit_von", "datum_von", "time", "uhrzeit", "zeit")
    private val endKeys = listOf("end", "ende", "bis", "end_at", "ends_at", "end_time", "uhrzeit_bis", "zeit_bis", "datum_bis")
    private val dateKeys = listOf("date", "datum", "day", "tag")
    private val titleKeys = listOf("title", "titel", "name", "bezeichnung", "therapie", "leistung", "kurzbezeichnung", "text", "label")
    private val placeKeys = listOf("place", "location", "ort", "raum", "room", "treffpunkt", "gebaeude")
    private val noteKeys = listOf("therapeut", "therapist", "mitarbeiter", "note", "hinweis", "bemerkung", "info")

    fun parse(page: JSONObject): List<Entry> {
        val known = parseKnown(page)
        if (known != null) return known
        val out = mutableListOf<Entry>()
        walk(page.optJSONObject("props") ?: page, null, out)
        return out.distinct().sortedWith(compareBy({ it.date }, { it.start }))
    }

    /**
     * The portal's own shape: props.entries = {"dd.MM.yyyy": [ {startDate, startTime,
     * endTime, bezeichnung, ort, behandlerNachname, behandlerGeschlecht,
     * terminBeschreibung, ohneZeit}, ... ]}. Returns null when the shape differs.
     */
    private fun parseKnown(page: JSONObject): List<Entry>? {
        val entries = page.optJSONObject("props")?.optJSONObject("entries") ?: return null
        val out = mutableListOf<Entry>()
        entries.keys().forEach { key ->
            val list = entries.optJSONArray(key) ?: return@forEach
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                val title = o.optString("bezeichnung").takeIf { it.isNotBlank() && it != "null" } ?: continue
                val day = date(o.optString("startDate")) ?: date(key) ?: continue
                val noTime = o.optBoolean("ohneZeit", false)
                val who = o.optString("behandlerNachname").takeIf { it.isNotBlank() && it != "null" }?.let { name ->
                    when (o.optString("behandlerGeschlecht")) {
                        "W" -> "Fr. $name"
                        "M" -> "Hr. $name"
                        else -> name
                    }
                }
                val desc = o.optString("terminBeschreibung").takeIf { it.isNotBlank() && it != "null" }
                out.add(
                    Entry(
                        date = day,
                        start = if (noTime) "" else time(o.optString("startTime")) ?: "",
                        end = if (noTime) "" else time(o.optString("endTime")) ?: "",
                        title = title.trim().trimEnd(','),
                        place = o.optString("ort").takeIf { it != "null" }?.trim() ?: "",
                        note = listOfNotNull(who, desc).joinToString(" · "),
                    )
                )
            }
        }
        return out.sortedWith(compareBy({ it.date }, { it.start }))
    }

    private fun walk(node: Any?, inheritedDate: String?, out: MutableList<Entry>) {
        when (node) {
            is JSONObject -> {
                val ownDate = findDate(node) ?: inheritedDate
                toEntry(node, ownDate)?.let { out.add(it); return }
                node.keys().forEach { k ->
                    val keyDate = date(k) ?: ownDate
                    walk(node.opt(k), keyDate, out)
                }
            }
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), inheritedDate, out)
        }
    }

    private fun str(o: JSONObject, keys: List<String>): String? {
        for (k in keys) {
            val match = o.keys().asSequence().firstOrNull { it.equals(k, ignoreCase = true) } ?: continue
            val v = o.opt(match)
            when (v) {
                is String -> if (v.isNotBlank()) return v.trim()
                is JSONObject -> str(v, titleKeys + listOf("value"))?.let { return it }
                is Number -> return v.toString()
            }
        }
        return null
    }

    private fun date(s: String): String? {
        dateRe.find(s)?.let { return it.value }
        deDateRe.find(s)?.let { val (d, m, y) = it.destructured; return "$y-$m-$d" }
        return null
    }

    private fun time(s: String): String? =
        timeRe.find(s.replace('T', ' '))?.let { val (h, m) = it.destructured; "%02d:%s".format(h.toInt(), m) }

    private fun findDate(o: JSONObject): String? = str(o, dateKeys)?.let { date(it) }

    private fun toEntry(o: JSONObject, inheritedDate: String?): Entry? {
        val startRaw = str(o, startKeys) ?: return null
        val start = time(startRaw) ?: return null
        val title = str(o, titleKeys) ?: return null
        val endRaw = str(o, endKeys)
        val day = date(startRaw) ?: findDate(o) ?: inheritedDate ?: return null
        return Entry(
            date = day,
            start = start,
            end = endRaw?.let { time(it) } ?: "",
            title = title,
            place = str(o, placeKeys) ?: "",
            note = str(o, noteKeys) ?: "",
        )
    }
}
