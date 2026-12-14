package de.rewuschel.tagesplan

import android.content.Intent
import android.net.Uri
import android.text.Editable
import android.text.TextWatcher
import android.widget.EditText
import android.widget.LinearLayout

/**
 * Personal crisis plan, built like a common safety plan: warning signs, what I can
 * do myself, places and people that do me good, who I ask for help, professional
 * help, reasons that hold me. Emergency numbers sit on top. Never behind the app
 * lock, and reachable from the launcher icon (long press).
 */
class CrisisActivity : Screen() {
    override val locked = false
    private val fields = mutableMapOf<String, EditText>()
    private var saved = Crisis()

    override fun build() {
        bandTitle.text = "Mein Krisenplan"
        bandSub.text = "Für schwere Momente. Schreib ihn in Ruhe, wenn es dir besser geht."

        section("Sofort Hilfe")
        hint("In akuter Gefahr: Notruf 112. Die Telefonseelsorge ist kostenlos, anonym und rund um die Uhr da.")
        for ((name, number) in EMERGENCY) dial(name, number, content, plain = number != "112")

        saved = Vault.journal(this).crisis
        part("signs", "1 · Warnzeichen", "Woran merke ich, dass eine Krise kommt? Gedanken, Gefühle, Verhalten.", saved.signs)
        part("selfHelp", "2 · Was ich selbst tun kann", "Skills, Ablenkung, was mich beruhigt.", saved.selfHelp)
        part("places", "3 · Orte und Menschen, die mir guttun", "Wo und mit wem fühle ich mich besser?", saved.places)
        part("people", "4 · Wen ich um Hilfe bitte", "Eine Person pro Zeile mit Nummer, z. B. Anna 0151 2345678", saved.people, calls = true)
        part("pros", "5 · Fachleute und Klinik", "Station, Therapeut:in, Hausarztpraxis … mit Nummer", saved.pros, calls = true)
        part("reasons", "6 · Was mich hält", "Gründe, für die es sich lohnt.", saved.reasons)
        hint("Wird automatisch und verschlüsselt auf dem Handy gespeichert.")
    }

    private fun part(key: String, title: String, help: String, value: String, calls: Boolean = false) {
        section(title)
        hint(help)
        val f = field("", value, lines = 3)
        fields[key] = f
        if (!calls) return
        val box = column()
        fun render() {
            box.removeAllViews()
            for ((name, number) in Phones.find(f.text.toString())) dial(name, number, box, plain = true)
        }
        f.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = render()
        })
        render()
    }

    private fun dial(name: String, number: String, parent: LinearLayout, plain: Boolean) {
        button("$name anrufen", plain = plain, parent = parent) {
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + number.filter { it.isDigit() || it == '+' })))
        }.apply { isAllCaps = false; contentDescription = "$name anrufen, $number" }
    }

    override fun onPause() {
        fun t(k: String) = fields[k]?.text?.toString()?.trimEnd() ?: ""
        val now = Crisis(t("signs"), t("selfHelp"), t("places"), t("people"), t("pros"), t("reasons"))
        if (now != saved) {
            Vault.editJournal(this) { it.copy(crisis = now) }
            saved = now
        }
        super.onPause()
    }

    companion object {
        private val EMERGENCY = listOf(
            "Notruf 112" to "112",
            "Telefonseelsorge 0800 111 0 111" to "08001110111",
            "Telefonseelsorge 0800 111 0 222" to "08001110222",
            "Ärztlicher Bereitschaftsdienst 116 117" to "116117",
        )
    }
}
