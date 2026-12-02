package de.rewuschel.tagesplan

/** One readable change of a single appointment. */
sealed class Change(val date: String, val time: String) {
    class Added(val e: Entry) : Change(e.date, e.start)
    class Cancelled(val e: Entry) : Change(e.date, e.start)
    class Moved(val from: Entry, val to: Entry) : Change(to.date, to.start)
    class Edited(val from: Entry, val to: Entry) : Change(to.date, to.start)
}

/** Turns the raw added/removed rows of a [PlanChange] into lines a person can read. */
object Changes {
    /**
     * Pairs a removed and an added row of the same day and title: a new time is a move,
     * the same time with another place or note is an edit. Unpaired rows are new or cancelled.
     */
    fun of(change: PlanChange): List<Change> {
        val out = mutableListOf<Change>()
        val added = change.added.toMutableList()
        for (r in change.removed) {
            val same = added.filter { it.date == r.date && it.title == r.title }
            val a = same.firstOrNull { it.start == r.start } ?: same.firstOrNull()
            if (a == null) {
                out += Change.Cancelled(r)
                continue
            }
            added.remove(a)
            out += if (a.start != r.start || a.end != r.end) Change.Moved(r, a) else Change.Edited(r, a)
        }
        out += added.map { Change.Added(it) }
        return out.sortedWith(compareBy({ it.date }, { it.time }))
    }

    private fun time(e: Entry) = if (e.start.isEmpty()) "" else e.start + (if (e.end.isNotEmpty()) "–" + e.end else "")
    private fun place(e: Entry) = if (e.place.isNotBlank()) " · " + e.place else ""

    /** "09:00–10:30 Therap. Gruppe · Raum 1" */
    fun entry(e: Entry) = listOf(time(e), e.title).filter { it.isNotEmpty() }.joinToString(" ") + place(e)

    fun line(c: Change): String = when (c) {
        is Change.Added -> "Neu: " + entry(c.e)
        is Change.Cancelled -> "Entfällt: " + entry(c.e)
        is Change.Moved -> "Verschoben: " + c.to.title + " " + time(c.from).ifEmpty { "ohne Zeit" } + " → " +
            time(c.to).ifEmpty { "ohne Zeit" } + place(c.to)
        is Change.Edited -> "Geändert: " + entry(c.to) + when {
            c.from.place != c.to.place -> " (vorher " + c.from.place.ifBlank { "ohne Ort" } + ")"
            c.to.note.isNotBlank() -> " (" + c.to.note + ")"
            else -> ""
        }
    }

    /** Notification title for the changes of one day. */
    fun headline(cs: List<Change>): String {
        val n = cs.size
        return when {
            cs.isEmpty() -> "Plan geändert"
            cs.all { it is Change.Cancelled } -> if (n == 1) "Termin entfällt" else "$n Termine entfallen"
            cs.all { it is Change.Added } -> if (n == 1) "Neuer Termin" else "$n neue Termine"
            cs.all { it is Change.Moved } -> if (n == 1) "Termin verschoben" else "$n Termine verschoben"
            else -> "Plan geändert"
        }
    }

    data class Message(val title: String, val text: String, val big: String)

    /**
     * Title, one-line text and expanded text of the plan-change notification. Every
     * change is written out ("Entfällt: 09:00–10:30 Therap. Gruppe · Raum 1"); a day
     * seen for the first time lists its appointments. [label] names a day.
     */
    fun message(change: PlanChange, entries: List<Entry>, hidden: Set<String>, label: (String) -> String): Message? {
        val days = (change.newDays + change.changedDays).distinct().sorted()
        if (days.isEmpty()) return null
        val all = of(change)
        fun visible(day: String) = entries.filter { it.date == day && it.title !in hidden }
        fun lines(day: String): List<String> =
            if (day in change.newDays) visible(day).map { entry(it) }.ifEmpty { listOf("Keine Termine") }
            else all.filter { it.date == day }.map { line(it) } +
                (if (visible(day).isEmpty()) listOf("Keine Termine mehr an diesem Tag") else emptyList())
        fun kind(day: String) = if (day in change.newDays) "Neuer Plan" else headline(all.filter { it.date == day })

        if (days.size == 1) {
            val d = days[0]
            val ls = lines(d)
            val text = ls.first() + if (ls.size > 1) " (+${ls.size - 1})" else ""
            return Message(kind(d) + ": " + label(d), text, ls.joinToString("\n"))
        }
        val first = lines(days[0])
        return Message(
            "Plan geändert: ${days.size} Tage",
            label(days[0]) + ": " + first.first(),
            days.joinToString("\n\n") { d -> kind(d) + ": " + label(d) + "\n" + lines(d).joinToString("\n") },
        )
    }
}
