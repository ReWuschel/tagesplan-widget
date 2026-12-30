package de.rewuschel.tagesplan

import org.json.JSONArray
import org.json.JSONObject

/** One rating scale of the daily check-in, rated 0..10. */
data class Scale(val key: String, val label: String, val low: String, val high: String)

/** The daily check-in for one day. [savedAt] is when it was last written, which may be days later. */
data class CheckIn(val day: String, val values: Map<String, Int>, val note: String, val savedAt: Long) {
    fun isEmpty() = values.isEmpty() && note.isBlank()
}

/**
 * A note for a coming appointment. [target] is an appointment title from the plan,
 * or "" for a general note. [done] is the day it was discussed, or "" while open.
 */
data class Note(val id: String, val day: String, val target: String, val text: String, val done: String, val savedAt: Long)

/** Personal crisis plan. Each field is free text, one item per line. */
data class Crisis(
    val signs: String = "",
    val selfHelp: String = "",
    val places: String = "",
    val people: String = "",
    val pros: String = "",
    val reasons: String = "",
)

/** One self-rating of a goal: how close am I, 0..10. At most one per goal and day. */
data class Rating(val day: String, val value: Int, val note: String, val savedAt: Long)

/**
 * A therapy goal. [closed] is the day it was reached or put aside, "" while active.
 * Renaming keeps the ratings: they belong to the id.
 */
data class Goal(
    val id: String,
    val title: String,
    val why: String,
    val created: String,
    val closed: String,
    val ratings: List<Rating>,
    val savedAt: Long,
) {
    fun latest(): Rating? = ratings.maxByOrNull { it.day }
    fun withRating(r: Rating) = copy(ratings = (ratings.filter { it.day != r.day } + r).sortedBy { it.day })
    fun withoutRating(day: String) = copy(ratings = ratings.filter { it.day != day })
    fun series(): List<Pair<String, Int>> = ratings.sortedBy { it.day }.map { it.day to it.value }
}

/** Everything the user writes. Stored encrypted on the device only (see Vault). */
data class Journal(
    val checkIns: Map<String, CheckIn> = emptyMap(),
    val notes: List<Note> = emptyList(),
    val crisis: Crisis = Crisis(),
    val scales: List<String> = Journal.DEFAULT_SCALES,
    val goals: List<Goal> = emptyList(),
    val stay: Stay = Stay(),
    val reflections: Map<String, Reflection> = emptyMap(),
) {
    fun withGoal(g: Goal): Journal = copy(goals = goals.map { if (it.id == g.id) g else it } + listOfNotNull(g.takeIf { n -> goals.none { it.id == n.id } }))
    fun withoutGoal(id: String): Journal = copy(goals = goals.filter { it.id != id })
    fun goal(id: String): Goal? = goals.firstOrNull { it.id == id }
    fun isEmpty() = checkIns.isEmpty() && notes.isEmpty() && goals.isEmpty() && reflections.isEmpty() && crisis == Crisis()

    fun withCheckIn(c: CheckIn): Journal =
        copy(checkIns = if (c.isEmpty()) checkIns - c.day else checkIns + (c.day to c))

    fun withReflection(r: Reflection): Journal =
        copy(reflections = if (r.isEmpty()) reflections - r.day else reflections + (r.day to r))

    fun withNote(n: Note): Journal = copy(notes = notes.filter { it.id != n.id } + n)
    fun withoutNote(id: String): Journal = copy(notes = notes.filter { it.id != id })

    /** Open notes for an appointment title, oldest first. */
    fun openNotes(target: String): List<Note> =
        notes.filter { it.done.isEmpty() && it.target == target }.sortedWith(compareBy({ it.day }, { it.savedAt }))

    /** Points of one scale from [from] to [to] (inclusive, yyyy-MM-dd), by day. */
    fun series(key: String, from: String, to: String): List<Pair<String, Int>> =
        checkIns.values.filter { it.day in from..to }.mapNotNull { c -> c.values[key]?.let { c.day to it } }.sortedBy { it.first }

    fun toJson(): JSONObject = JSONObject()
        .put("v", 1)
        .put("checkIns", JSONArray().apply {
            checkIns.values.sortedBy { it.day }.forEach { c ->
                put(JSONObject().put("day", c.day).put("note", c.note).put("savedAt", c.savedAt)
                    .put("values", JSONObject().apply { c.values.forEach { (k, v) -> put(k, v) } }))
            }
        })
        .put("notes", JSONArray().apply {
            notes.forEach { n ->
                put(JSONObject().put("id", n.id).put("day", n.day).put("target", n.target)
                    .put("text", n.text).put("done", n.done).put("savedAt", n.savedAt))
            }
        })
        .put("crisis", JSONObject().put("signs", crisis.signs).put("selfHelp", crisis.selfHelp)
            .put("places", crisis.places).put("people", crisis.people).put("pros", crisis.pros)
            .put("reasons", crisis.reasons))
        .put("scales", JSONArray(scales))
        .put("goals", JSONArray().apply {
            goals.forEach { g ->
                put(JSONObject().put("id", g.id).put("title", g.title).put("why", g.why).put("created", g.created)
                    .put("closed", g.closed).put("savedAt", g.savedAt)
                    .put("ratings", JSONArray().apply {
                        g.ratings.forEach { r ->
                            put(JSONObject().put("day", r.day).put("value", r.value).put("note", r.note).put("savedAt", r.savedAt))
                        }
                    }))
            }
        })
        .put("stay", JSONObject().put("arrival", stay.arrival).put("departure", stay.departure)
            .put("pace", stay.pace).put("savedAt", stay.savedAt))
        .put("reflections", JSONArray().apply {
            reflections.values.sortedBy { it.day }.forEach { r ->
                put(JSONObject().put("day", r.day).put("savedAt", r.savedAt)
                    .put("answers", JSONObject().apply { r.answers.forEach { (k, v) -> put(k, v) } }))
            }
        })

    companion object {
        val SCALES = listOf(
            Scale("mood", "Stimmung", "sehr schlecht", "sehr gut"),
            Scale("tension", "Anspannung", "keine", "extrem"),
            Scale("sleep", "Schlaf", "sehr schlecht", "sehr gut"),
            Scale("energy", "Antrieb", "keiner", "sehr viel"),
            Scale("anxiety", "Angst", "keine", "extrem"),
        )
        val DEFAULT_SCALES = listOf("mood", "tension", "sleep")

        fun scale(key: String) = SCALES.firstOrNull { it.key == key }

        fun fromJson(o: JSONObject): Journal {
            val checkIns = mutableMapOf<String, CheckIn>()
            o.optJSONArray("checkIns")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val c = arr.getJSONObject(i)
                    val vals = c.optJSONObject("values") ?: JSONObject()
                    val values = vals.keys().asSequence().associateWith { vals.getInt(it).coerceIn(0, 10) }
                    val day = c.getString("day")
                    checkIns[day] = CheckIn(day, values, c.optString("note"), c.optLong("savedAt"))
                }
            }
            val notes = mutableListOf<Note>()
            o.optJSONArray("notes")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val n = arr.getJSONObject(i)
                    notes += Note(n.getString("id"), n.optString("day"), n.optString("target"), n.optString("text"),
                        n.optString("done"), n.optLong("savedAt"))
                }
            }
            val c = o.optJSONObject("crisis") ?: JSONObject()
            val crisis = Crisis(c.optString("signs"), c.optString("selfHelp"), c.optString("places"),
                c.optString("people"), c.optString("pros"), c.optString("reasons"))
            val scales = o.optJSONArray("scales")?.let { a -> (0 until a.length()).map { a.getString(it) } }
                ?.filter { scale(it) != null } ?: DEFAULT_SCALES
            val goals = mutableListOf<Goal>()
            o.optJSONArray("goals")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val g = arr.getJSONObject(i)
                    val rs = g.optJSONArray("ratings") ?: JSONArray()
                    val ratings = (0 until rs.length()).map { k ->
                        val r = rs.getJSONObject(k)
                        Rating(r.getString("day"), r.getInt("value").coerceIn(0, 10), r.optString("note"), r.optLong("savedAt"))
                    }.sortedBy { it.day }
                    goals += Goal(g.getString("id"), g.optString("title"), g.optString("why"), g.optString("created"),
                        g.optString("closed"), ratings, g.optLong("savedAt"))
                }
            }
            val s = o.optJSONObject("stay") ?: JSONObject()
            val pace = s.optInt("pace", Stay.TWO_WEEKS).takeIf { p -> Stay.PACES.any { it.first == p } } ?: Stay.TWO_WEEKS
            val stay = Stay(s.optString("arrival"), s.optString("departure"), pace, s.optLong("savedAt"))
            val reflections = mutableMapOf<String, Reflection>()
            o.optJSONArray("reflections")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val r = arr.getJSONObject(i)
                    val a = r.optJSONObject("answers") ?: JSONObject()
                    val day = r.getString("day")
                    reflections[day] = Reflection(day, a.keys().asSequence().associateWith { a.getString(it) }, r.optLong("savedAt"))
                }
            }
            return Journal(checkIns, notes, crisis, scales, goals, stay, reflections)
        }

        /**
         * Combine a restored backup with what is on the phone. Per day, note, goal, reflection
         * and for the stay the newer save wins; goal ratings are combined per day the same way. The crisis plan
         * and the scale choice on the phone win unless the phone has none.
         */
        fun merge(local: Journal, other: Journal): Journal {
            // Local first: maxBy keeps the first of equal saves, so on a tie the phone wins.
            val checkIns = (local.checkIns.values + other.checkIns.values)
                .groupBy { it.day }.mapValues { (_, l) -> l.maxBy { it.savedAt } }
            val notes = (local.notes + other.notes).groupBy { it.id }.values.map { l -> l.maxBy { it.savedAt } }
            val goals = (local.goals + other.goals).groupBy { it.id }.values.map { l ->
                val base = l.maxBy { it.savedAt }
                val ratings = l.flatMap { it.ratings }.groupBy { it.day }.values.map { rs -> rs.maxBy { it.savedAt } }
                base.copy(ratings = ratings.sortedBy { it.day })
            }
            val reflections = (local.reflections.values + other.reflections.values)
                .groupBy { it.day }.mapValues { (_, l) -> l.maxBy { it.savedAt } }
            val order = local.goals.map { it.id }
            return Journal(
                checkIns,
                notes.sortedBy { it.savedAt },
                if (local.crisis == Crisis()) other.crisis else local.crisis,
                if (local.isEmpty()) other.scales else local.scales,
                goals.sortedBy { g -> order.indexOf(g.id).let { if (it < 0) Int.MAX_VALUE else it } },
                if (other.stay.savedAt > local.stay.savedAt) other.stay else local.stay,
                reflections,
            )
        }

        fun decode(json: String?): Journal = if (json.isNullOrEmpty()) Journal() else fromJson(JSONObject(json))
    }
}

/**
 * Every plan day ever fetched, so past plans stay visible after the plan cache drops them.
 * Days before today are kept as last seen; today and later follow the current plan cache.
 */
object Archive {
    fun update(archive: Map<String, List<Entry>>, plan: List<Entry>, today: String): Map<String, List<Entry>> =
        archive.filterKeys { it < today } + plan.filter { it.date >= today }.groupBy { it.date }

    fun encode(a: Map<String, List<Entry>>): String =
        JSONObject().apply { a.toSortedMap().forEach { (d, l) -> put(d, JSONArray(Plan.encode(l))) } }.toString()

    /** Days from a restored backup fill gaps; days on the phone win. */
    fun merge(local: Map<String, List<Entry>>, other: Map<String, List<Entry>>) = other + local

    fun decode(json: String?): Map<String, List<Entry>> {
        if (json.isNullOrEmpty()) return emptyMap()
        val o = JSONObject(json)
        return o.keys().asSequence().associateWith { Plan.decode(o.getJSONArray(it).toString()) }
    }
}

/** Phone numbers in free text lines, for call buttons. "Anna 0151 234567" -> ("Anna", "0151234567"). */
object Phones {
    private val number = Regex("""(\+?[0-9][0-9 /()\-]{3,}[0-9])""")

    fun find(text: String): List<Pair<String, String>> = text.lines().mapNotNull { line ->
        val m = number.find(line) ?: return@mapNotNull null
        val digits = m.value.filter { it.isDigit() || it == '+' }
        if (digits.count { it.isDigit() } < 5) return@mapNotNull null
        val label = line.removeRange(m.range).trim(' ', ':', '-', ',', '–').ifEmpty { m.value.trim() }
        label to digits
    }
}
