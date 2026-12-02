package de.rewuschel.tagesplan

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

open class LoginException(message: String) : Exception(message)

/** The portal rejected the stored username or password. Retrying with it can lock the account. */
class BadCredentials(message: String) : LoginException(message)

/**
 * Talks to the patient portal. The portal is a Laravel + Inertia app:
 * login is POST / with JSON {email, password}, guarded by the XSRF-TOKEN
 * cookie. With the X-Inertia header, pages answer with JSON page objects.
 */
class PlanClient {
    private val base = "https://meinbereich.dbkg.de"
    private val cookies = mutableMapOf<String, Cookie>()
    private var inertiaVersion = ""

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                cookies.forEach { this@PlanClient.cookies[it.name] = it }
            }
            override fun loadForRequest(url: HttpUrl): List<Cookie> = cookies.values.toList()
        })
        .build()

    private fun xsrf(): String =
        cookies["XSRF-TOKEN"]?.value?.let { URLDecoder.decode(it, "UTF-8") } ?: ""

    private fun inertia(builder: Request.Builder): Request.Builder = builder
        .header("User-Agent", "Mozilla/5.0 (Linux; Android) Tagesplan")
        .header("Accept", "text/html, application/xhtml+xml")
        .header("X-Requested-With", "XMLHttpRequest")
        .header("X-Inertia", "true")
        .header("X-Inertia-Version", inertiaVersion)
        .header("X-XSRF-TOKEN", xsrf())

    private fun bootstrap() {
        val req = Request.Builder().url("$base/").header("User-Agent", "Mozilla/5.0 (Linux; Android) Tagesplan").build()
        http.newCall(req).execute().use { resp ->
            val html = resp.body?.string() ?: ""
            val m = Regex("""data-page="app" type="application/json">(.*?)</script>""", RegexOption.DOT_MATCHES_ALL).find(html)
            if (m != null) inertiaVersion = JSONObject(m.groupValues[1]).optString("version")
        }
    }

    fun login(email: String, password: String) {
        cookies.clear()
        bootstrap()
        val body = JSONObject().put("username", email).put("password", password).toString()
            .toRequestBody("application/json".toMediaType())
        val req = inertia(Request.Builder().url("$base/").post(body)).build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (resp.code == 429) throw LoginException("Zu viele Versuche. Bitte später erneut.")
            val page = runCatching { JSONObject(text) }.getOrNull()
            val errors = page?.optJSONObject("props")?.optJSONObject("errors")
            if (errors != null && errors.length() > 0) {
                val first = errors.keys().next()
                throw BadCredentials(errors.optString(first, "Anmeldung fehlgeschlagen"))
            }
            if (page?.optString("component") == "Auth/Login") throw BadCredentials("Anmeldung fehlgeschlagen")
            if (!resp.isSuccessful && resp.code != 409) throw LoginException("Server-Fehler ${resp.code}")
        }
    }

    /** Returns the Inertia page object of /mein-therapieplan. */
    fun fetchPlanPage(): JSONObject {
        val req = inertia(Request.Builder().url("$base/mein-therapieplan")).build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) throw LoginException("Plan nicht ladbar (${resp.code})")
            val page = JSONObject(text)
            if (page.optString("component") == "Auth/Login") throw LoginException("Sitzung abgelaufen")
            return page
        }
    }
}
