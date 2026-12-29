// Tagesplan for iPhone: a Scriptable widget that shows today's therapy plan from the
// "Mein Bereich" patient portal (meinbereich.dbkg.de). Unofficial private project,
// not affiliated with the clinic or the portal operator.
//
// Run the script once in the Scriptable app to log in. Then add a Scriptable widget
// to the home screen and pick this script. Username and password stay in the iOS
// Keychain on this phone and go only to the portal itself.
//
// Source and updates: https://github.com/ReWuschel/tagesplan-widget (folder ios/)

const VERSION = "1.1"
const BASE = "https://meinbereich.dbkg.de"
const UPDATE_BASE = "https://raw.githubusercontent.com/ReWuschel/tagesplan-widget/master/ios/"
const UA = "Mozilla/5.0 (iPhone; iOS) Tagesplan"
const KEY_USER = "tagesplan.user"
const KEY_PASS = "tagesplan.pass"
const FETCH_EVERY_MIN = 15      // a widget run logs in at most this often
const UPDATE_EVERY_H = 6
const REMIND_CHOICES = [0, 5, 10, 15, 20, 30]
const REMIND_PREFIX = "tagesplan-remind-"

// Portal look: yellow band, striped gray rows, yellow mark on the current row.
const C = {
  yellow: "#ffcc00", yellowSoft: "#fff4c2", ink: "#111827", sub: "#4b5563", brown: "#5c4a00",
  tag: "#8a6d00", row1: "#f9fafb", row2: "#f3f4f6", white: "#ffffff",
}

// ---------------------------------------------------------------- dates

const pad = n => String(n).padStart(2, "0")
const ymd = d => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
const hm = d => `${pad(d.getHours())}:${pad(d.getMinutes())}`
const today = () => ymd(new Date())
const nowTime = () => hm(new Date())

function parseDay(day) {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(day)
  return m ? new Date(+m[1], +m[2] - 1, +m[3]) : null
}

/** Date of HH:mm on yyyy-MM-dd, or null. */
function at(day, time) {
  const d = parseDay(day)
  const t = /^(\d{2}):(\d{2})$/.exec(time || "")
  if (!d || !t) return null
  d.setHours(+t[1], +t[2], 0, 0)
  return d
}

const WEEKDAYS = ["Sonntag", "Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag"]

/** "Heute", "Morgen" or "Mittwoch". */
function relative(day) {
  const d = parseDay(day)
  if (!d) return day
  const t = new Date(); t.setDate(t.getDate() + 1)
  if (day === today()) return "Heute"
  if (day === ymd(t)) return "Morgen"
  return WEEKDAYS[d.getDay()]
}

/** "Montag, 30.11." */
function longDay(day) {
  const d = parseDay(day)
  return d ? `${WEEKDAYS[d.getDay()]}, ${pad(d.getDate())}.${pad(d.getMonth() + 1)}.` : day
}

/** "Mo. 30.11." */
function shortDay(day) {
  const d = parseDay(day)
  return d ? `${WEEKDAYS[d.getDay()].slice(0, 2)}. ${pad(d.getDate())}.${pad(d.getMonth() + 1)}.` : day
}

function nextMidnight() {
  const d = new Date(); d.setDate(d.getDate() + 1); d.setHours(0, 0, 5, 0)
  return d
}

// ---------------------------------------------------------------- portal

class LoginError extends Error {}
/** The portal rejected the stored username or password. Retrying with it can lock the account. */
class BadCredentials extends LoginError {}
class Offline extends Error {}

/**
 * The portal is a Laravel + Inertia app. GET / sets the XSRF-TOKEN cookie and carries the
 * Inertia version in data-page. Login is POST / with JSON {username, password}. With the
 * X-Inertia header, pages answer with JSON page objects. Cookies and redirects are handled
 * here by hand, so the session cookie that a redirect sets is never lost.
 *
 * If the manual mode fails on this iPhone (Scriptable's onRedirect behaves differently than
 * expected), login falls back once to system redirects with iOS's own cookie store.
 * The mode that worked is remembered in state.json.
 */
class Portal {
  constructor({ manual = true, budget = 60 } = {}) {
    this.jar = {}
    this.version = ""
    this.manual = manual
    this.deadline = Date.now() + budget * 1000
  }

  xsrf() {
    const v = this.jar["XSRF-TOKEN"]
    try { return v ? decodeURIComponent(v) : "" } catch (e) { return v }
  }

  keep(resp) {
    for (const c of (resp && resp.cookies) || []) {
      if (c && c.name) this.jar[c.name] = c.value
    }
  }

  headers(inertia) {
    const h = { "User-Agent": UA }
    // With system redirects, iOS sends its stored cookies itself; a manual header could clash.
    const cookie = Object.entries(this.jar).map(([k, v]) => `${k}=${v}`).join("; ")
    if (cookie && this.manual) h["Cookie"] = cookie
    if (inertia) {
      Object.assign(h, {
        "Accept": "text/html, application/xhtml+xml",
        "X-Requested-With": "XMLHttpRequest",
        "X-Inertia": "true",
        "X-Inertia-Version": this.version,
        "X-XSRF-TOKEN": this.xsrf(),
      })
    }
    return h
  }

  /** One request, following up to 5 redirects by hand. Returns {status, text}. */
  async call(path, { method = "GET", json = null, inertia = true } = {}) {
    let url = path.startsWith("http") ? path : BASE + path
    for (let hop = 0; hop < 6; hop++) {
      const left = (this.deadline - Date.now()) / 1000
      if (left < 2) throw new Offline("Zeitlimit")
      const req = new Request(url)
      req.method = method
      req.timeoutInterval = Math.min(15, left)
      // Scriptable may hand out a copy of req.headers, so build the object first, assign once.
      const h = this.headers(inertia)
      if (json) {
        h["Content-Type"] = "application/json"
        req.body = JSON.stringify(json)
      }
      req.headers = h
      if (this.manual) req.onRedirect = () => null
      let text
      try {
        text = await req.loadString()
      } catch (e) {
        // A stopped redirect might surface as an error that still carries the 30x response.
        if (!(req.response && req.response.statusCode)) throw new Offline(String(e && e.message || e))
        text = ""
      }
      const resp = req.response || {}
      this.keep(resp)
      const status = resp.statusCode || 0
      const loc = header(resp.headers, "Location")
      if ([301, 302, 303, 307, 308].includes(status) && loc) {
        url = absolute(loc, url)
        // Only https hosts of the portal operator (the portal bounces through its sign-on host
        // auth.dbkg.de on the first visit). Cookies and the password go nowhere else.
        if (!/^https:\/\/([a-z0-9-]+\.)*dbkg\.de([\/?#]|$)/i.test(url)) throw new LoginError("Unerwartete Weiterleitung")
        if (status !== 307 && status !== 308) { method = "GET"; json = null }
        continue
      }
      return { status, text }
    }
    throw new LoginError("Zu viele Weiterleitungen")
  }

  async login(user, pass) {
    try {
      await this.loginOnce(user, pass)
    } catch (e) {
      if (!(e instanceof Offline) || !this.manual || e.message === "Zeitlimit") throw e
      this.manual = false
      await this.loginOnce(user, pass)
    }
  }

  async loginOnce(user, pass) {
    this.jar = {}
    const home = await this.call("/", { inertia: false })
    const m = /data-page="app" type="application\/json">([\s\S]*?)<\/script>/.exec(home.text || "")
    if (m) { try { this.version = JSON.parse(m[1]).version || "" } catch (e) {} }
    const r = await this.call("/", { method: "POST", json: { username: user, password: pass } })
    if (r.status === 429) throw new LoginError("Zu viele Versuche. Bitte später erneut.")
    const page = tryJson(r.text)
    const errors = page && page.props && page.props.errors
    if (errors && Object.keys(errors).length) {
      throw new BadCredentials(String(errors[Object.keys(errors)[0]] || "Anmeldung fehlgeschlagen"))
    }
    if (page && page.component === "Auth/Login") throw new BadCredentials("Anmeldung fehlgeschlagen")
    if ((r.status < 200 || r.status >= 300) && r.status !== 409) throw new LoginError(`Server-Fehler ${r.status}`)
  }

  /** The Inertia page object of /mein-therapieplan. */
  async planPage() {
    const r = await this.call("/mein-therapieplan")
    if (r.status < 200 || r.status >= 300) throw new LoginError(`Plan nicht ladbar (${r.status})`)
    const page = tryJson(r.text)
    if (!page) throw new LoginError("Plan nicht lesbar")
    if (page.component === "Auth/Login") throw new LoginError("Sitzung abgelaufen")
    return page
  }
}

/** Location header against the URL that sent it (the sign-on host may redirect relatively). */
function absolute(loc, from) {
  if (/^https?:\/\//i.test(loc)) return loc
  const origin = /^(https?:\/\/[^\/?#]+)/i.exec(from)[1]
  if (loc.startsWith("//")) return from.split(":")[0] + ":" + loc
  if (loc.startsWith("/")) return origin + loc
  if (loc.startsWith("?")) return from.split("?")[0] + loc
  return from.replace(/[?#].*$/, "").replace(/[^\/]*$/, "") + loc
}

function header(headers, name) {
  if (!headers) return null
  const k = Object.keys(headers).find(k => k.toLowerCase() === name.toLowerCase())
  return k ? headers[k] : null
}

function tryJson(s) { try { return JSON.parse(s) } catch (e) { return null } }

// ---------------------------------------------------------------- plan

const clean = v => (v === null || v === undefined || v === "null") ? "" : String(v).trim()

function deDate(s) {
  let m = /(\d{4})-(\d{2})-(\d{2})/.exec(s || "")
  if (m) return m[0]
  m = /(\d{2})\.(\d{2})\.(\d{4})/.exec(s || "")
  return m ? `${m[3]}-${m[2]}-${m[1]}` : null
}

function clock(s) {
  const m = /(?:^|\D)(\d{1,2}):(\d{2})/.exec(String(s || "").replace("T", " "))
  return m ? `${pad(+m[1])}:${m[2]}` : null
}

const byDayTime = (a, b) => a.date.localeCompare(b.date) || a.start.localeCompare(b.start)

/**
 * props.entries = {"dd.MM.yyyy": [{startDate, startTime, endTime, bezeichnung, ort,
 * behandlerNachname, behandlerGeschlecht, terminBeschreibung, ohneZeit}, ...]}.
 */
function parsePlan(page) {
  const entries = (page && page.props && page.props.entries) || {}
  const out = []
  for (const key of Object.keys(entries)) {
    const list = Array.isArray(entries[key]) ? entries[key] : []
    for (const o of list) {
      if (!o || typeof o !== "object") continue
      const title = clean(o.bezeichnung).replace(/,+$/, "")
      const date = deDate(clean(o.startDate)) || deDate(key)
      if (!title || !date) continue
      const noTime = o.ohneZeit === true
      const last = clean(o.behandlerNachname)
      const who = last ? ({ W: "Fr. ", M: "Hr. " }[o.behandlerGeschlecht] || "") + last : ""
      out.push({
        date,
        start: noTime ? "" : clock(o.startTime) || "",
        end: noTime ? "" : clock(o.endTime) || "",
        title,
        place: clean(o.ort),
        note: [who, clean(o.terminBeschreibung)].filter(Boolean).join(" · "),
      })
    }
  }
  return out.sort(byDayTime)
}

/**
 * The portal returns only one day at a time. Keep earlier fetched days (from today on)
 * and replace each day the fresh fetch contains. An empty answer means today has nothing (left).
 */
function merge(old, fresh, day, todayEmpty) {
  const freshDays = new Set(fresh.map(e => e.date))
  if (todayEmpty && fresh.length === 0) freshDays.add(day)
  return old.filter(e => e.date >= day && !freshDays.has(e.date)).concat(fresh).sort(byDayTime)
}

const sig = e => [e.start, e.end, e.title, e.place, e.note].join("\u0001")
const same = (a, b) => a.date === b.date && sig(a) === sig(b)

/** Days that are new or changed from today on. Pass the merged plan as now. */
function diff(old, now, day, hidden) {
  const group = list => {
    const g = {}
    for (const e of list) if (!hidden.has(e.title) && e.date >= day) (g[e.date] = g[e.date] || []).push(e)
    return g
  }
  const before = group(old), after = group(now)
  const ch = { newDays: [], changedDays: [], added: [], removed: [] }
  const days = [...new Set(Object.keys(before).concat(Object.keys(after)))].sort()
  for (const d of days) {
    const b = (before[d] || []).slice().sort((x, y) => sig(x).localeCompare(sig(y)))
    const a = (after[d] || []).slice().sort((x, y) => sig(x).localeCompare(sig(y)))
    if (a.length === b.length && a.every((e, i) => same(e, b[i]))) continue
    ;(b.length ? ch.changedDays : ch.newDays).push(d)
    ch.added.push(...a.filter(e => !b.some(x => same(x, e))))
    ch.removed.push(...b.filter(e => !a.some(x => same(x, e))))
  }
  ch.added.sort(byDayTime); ch.removed.sort(byDayTime)
  return ch
}

/** Pairs removed and added rows of the same day and title into moves and edits. */
function changesOf(ch) {
  const out = []
  const added = ch.added.slice()
  for (const r of ch.removed) {
    const cands = added.filter(a => a.date === r.date && a.title === r.title)
    const a = cands.find(x => x.start === r.start) || cands[0]
    if (!a) { out.push({ kind: "cancelled", e: r, date: r.date, time: r.start }); continue }
    added.splice(added.indexOf(a), 1)
    const kind = (a.start !== r.start || a.end !== r.end) ? "moved" : "edited"
    out.push({ kind, from: r, e: a, date: a.date, time: a.start })
  }
  for (const a of added) out.push({ kind: "added", e: a, date: a.date, time: a.start })
  return out.sort((x, y) => x.date.localeCompare(y.date) || x.time.localeCompare(y.time))
}

const span = e => e.start ? e.start + (e.end ? "–" + e.end : "") : ""
const where = e => e.place ? " · " + e.place : ""
/** "09:00–10:30 Therap. Gruppe · Raum 1" */
const entryLine = e => [span(e), e.title].filter(Boolean).join(" ") + where(e)

function changeLine(c) {
  switch (c.kind) {
    case "added": return "Neu: " + entryLine(c.e)
    case "cancelled": return "Entfällt: " + entryLine(c.e)
    case "moved": return `Verschoben: ${c.e.title} ${span(c.from) || "ohne Zeit"} → ${span(c.e) || "ohne Zeit"}${where(c.e)}`
    default: return "Geändert: " + entryLine(c.e) + (
      c.from.place !== c.e.place ? ` (vorher ${c.from.place || "ohne Ort"})` : c.e.note ? ` (${c.e.note})` : "")
  }
}

function headline(cs) {
  const n = cs.length
  const all = k => cs.length && cs.every(c => c.kind === k)
  if (all("cancelled")) return n === 1 ? "Termin entfällt" : `${n} Termine entfallen`
  if (all("added")) return n === 1 ? "Neuer Termin" : `${n} neue Termine`
  if (all("moved")) return n === 1 ? "Termin verschoben" : `${n} Termine verschoben`
  return "Plan geändert"
}

/** {title, body} of the plan-change notification, or null. */
function changeMessage(ch, entries, hidden, label) {
  const days = [...new Set(ch.newDays.concat(ch.changedDays))].sort()
  if (!days.length) return null
  const all = changesOf(ch)
  const visible = d => entries.filter(e => e.date === d && !hidden.has(e.title))
  const lines = d => ch.newDays.includes(d)
    ? (visible(d).map(entryLine).length ? visible(d).map(entryLine) : ["Keine Termine"])
    : all.filter(c => c.date === d).map(changeLine).concat(visible(d).length ? [] : ["Keine Termine mehr an diesem Tag"])
  const kind = d => ch.newDays.includes(d) ? "Neuer Plan" : headline(all.filter(c => c.date === d))
  if (days.length === 1) return { title: `${kind(days[0])}: ${label(days[0])}`, body: lines(days[0]).join("\n") }
  return {
    title: `Plan geändert: ${days.length} Tage`,
    body: days.map(d => `${kind(d)}: ${label(d)}\n${lines(d).join("\n")}`).join("\n\n"),
  }
}

// ---------------------------------------------------------------- day view

/** Today while something is left; afterwards the next day with a plan. */
function pickDay(entries) {
  const t = today(), now = nowTime()
  // Same rule as "done" in dayView: an entry without an end is open during its start minute.
  const left = entries.some(e => e.date === t && (e.end ? e.end > now : e.start >= now))
  const later = entries.filter(e => e.date > t).map(e => e.date).sort()[0]
  return left || !later ? t : later
}

/** Rows of the shown day with a state each: done, now, next or later. */
function dayView(state) {
  const hidden = new Set(state.hidden)
  const visible = state.plan.filter(e => !hidden.has(e.title))
  const day = pickDay(visible)
  const rows = visible.filter(e => e.date === day).sort((a, b) => a.start.localeCompare(b.start))
  const hiddenCount = state.plan.filter(e => e.date === day).length - rows.length
  const t = today(), now = nowTime()
  const timeless = e => !e.start
  const running = e => e.end && e.start <= now && now < e.end
  const done = e => !timeless(e) && (e.end || e.start) <= now && !(!e.end && e.start === now)
  const anyRunning = rows.some(running)
  const firstOpen = rows.findIndex(e => !timeless(e) && !done(e))
  // Entries without a time sort first; on a later day the first timed entry is "next".
  const firstTimed = Math.max(0, rows.findIndex(e => !timeless(e)))
  const states = rows.map((e, i) => {
    if (day > t) return i === firstTimed ? "next" : "later"
    if (day < t) return "done"
    if (timeless(e)) return "later"
    if (running(e)) return "now"
    if (done(e)) return "done"
    return !anyRunning && i === firstOpen ? "next" : "later"
  })
  return { day, rows, states, hiddenCount }
}

/** Next moment the widget should re-render: a start or end ahead, or midnight. */
function nextBoundary(view) {
  const nowMs = Date.now()
  const times = []
  for (const e of view.rows) {
    const s = at(view.day, e.start), en = at(view.day, e.end)
    if (s) times.push(s.getTime())
    if (en) times.push(en.getTime())
    if (s && !en) times.push(s.getTime() + 60000)
  }
  times.push(nextMidnight().getTime())
  return new Date(Math.min(...times.filter(x => x > nowMs)))
}

// ---------------------------------------------------------------- storage

function files() { return FileManager.local() }

function statePath() {
  const fm = files()
  const dir = fm.joinPath(fm.libraryDirectory(), "tagesplan")
  if (!fm.fileExists(dir)) fm.createDirectory(dir, true)
  return fm.joinPath(dir, "state.json")
}

function loadState() {
  const fm = files(), p = statePath()
  const s = fm.fileExists(p) ? tryJson(fm.readString(p)) || {} : {}
  return Object.assign({ plan: [], at: 0, error: null, hidden: [], types: {}, remind: 0, update: null }, s)
}

function saveState(s) { files().writeString(statePath(), JSON.stringify(s)) }

function creds() {
  if (!Keychain.contains(KEY_USER) || !Keychain.contains(KEY_PASS)) return null
  return { user: Keychain.get(KEY_USER), pass: Keychain.get(KEY_PASS) }
}

function forgetPassword() { if (Keychain.contains(KEY_PASS)) Keychain.remove(KEY_PASS) }

// ---------------------------------------------------------------- refresh

/**
 * Logs in fresh, loads the plan, merges it into the cache and posts a notification when a
 * day is new or changed. Errors land in state.error; bad credentials also drop the password.
 */
async function refresh(state, { notify = true, throwBad = false, budget = 60 } = {}) {
  const c = creds()
  if (!c) return state
  const day = today()
  // Count every attempt, failed ones too, and save it before going online: a second widget
  // process that starts now sees it and skips its own login.
  state.tryAt = Date.now()
  saveState(state)
  try {
    const portal = new Portal({ manual: state.redirects !== "system", budget })
    await portal.login(c.user, c.pass)
    const page = await portal.planPage()
    const fresh = parsePlan(page)
    const firstLoad = !state.at
    const merged = merge(state.plan, fresh, day, page.component === "TherapyPlan")
    for (const e of fresh) (state.types[e.title] = state.types[e.title] || {})[e.date] = 1
    pruneTypes(state, day)
    const old = state.plan
    state.plan = merged
    state.redirects = portal.manual ? "manual" : "system"
    state.at = Date.now()
    state.error = null
    if (notify && !firstLoad) {
      const hidden = new Set(state.hidden)
      const msg = changeMessage(diff(old, merged, day, hidden), merged, hidden, d => `${relative(d)}, ${shortDay(d)}`)
      // Same change, same identifier: if two widget processes both notice it, iOS shows it once.
      // A failed notification (permission off) must not turn a good fetch into an error.
      if (msg) {
        try { await post(msg.title, msg.body, "tagesplan-change", "tagesplan-change-" + hash(msg.title + msg.body)) } catch (e) {}
      }
    }
  } catch (e) {
    if (e instanceof BadCredentials) {
      // Stop logging in every few minutes with a rejected password: it could lock the account.
      forgetPassword()
      state.error = "Anmeldung abgelehnt – bitte neu anmelden"
      if (throwBad) { saveState(state); throw e }
    } else if (e instanceof Offline) {
      state.error = "Keine Verbindung" + (state.at ? " · Stand " + hm(new Date(state.at)) : "")
    } else {
      state.error = (e && e.message) || "Fehler"
    }
  }
  saveState(state)
  await scheduleReminders(state)
  return state
}

function hash(s) {
  let h = 5381
  for (let i = 0; i < s.length; i++) h = (h * 33 + s.charCodeAt(i)) >>> 0
  return h.toString(36)
}

/** Forget days older than 60 days, and types not seen since then (unless hidden). */
function pruneTypes(state, day) {
  const d = parseDay(day); d.setDate(d.getDate() - 60)
  const cut = ymd(d), hidden = new Set(state.hidden)
  for (const t of Object.keys(state.types)) {
    for (const k of Object.keys(state.types[t])) if (k < cut) delete state.types[t][k]
    if (!Object.keys(state.types[t]).length && !hidden.has(t)) delete state.types[t]
  }
}

async function post(title, body, thread, id) {
  const n = new Notification()
  if (id) n.identifier = id
  n.title = title
  n.body = body
  n.threadIdentifier = thread
  n.sound = "default"
  n.openURL = URLScheme.forRunningScript()
  await n.schedule()
}

/** One pending notification per visible appointment ahead, N minutes before its start. */
async function scheduleReminders(state) {
  // Notifications off or refused: reminders are a bonus, never a reason to fail.
  try { await armReminders(state) } catch (e) {}
}

async function armReminders(state) {
  const pending = await Notification.allPending()
  const ours = pending.map(n => n.identifier).filter(id => id && id.startsWith(REMIND_PREFIX))
  if (ours.length) await Notification.removePending(ours)
  const min = state.remind
  if (!min || !creds()) return
  const hidden = new Set(state.hidden)
  const nowMs = Date.now()
  const ahead = state.plan
    .filter(e => !hidden.has(e.title) && e.start)
    .map(e => ({ e, when: at(e.date, e.start).getTime() - min * 60000 }))
    .filter(x => x.when > nowMs)
    .sort((a, b) => a.when - b.when)
    .slice(0, 40) // iOS keeps at most 64 pending notifications per app
  for (const { e, when } of ahead) {
    const n = new Notification()
    n.identifier = `${REMIND_PREFIX}${e.date} ${e.start} ${hash(sig(e))}`
    n.threadIdentifier = "tagesplan-remind"
    n.title = `In ${min} Min: ${e.title}`
    n.body = span(e) + [e.place, e.note].filter(Boolean).map(s => " · " + s).join("")
    n.sound = "default"
    n.openURL = URLScheme.forRunningScript()
    n.setTriggerDate(new Date(when))
    await n.schedule()
  }
}

// ---------------------------------------------------------------- update

const newer = (a, b) => {
  const x = String(a).split(".").map(Number), y = String(b).split(".").map(Number)
  for (let i = 0; i < Math.max(x.length, y.length); i++) {
    if ((x[i] || 0) !== (y[i] || 0)) return (x[i] || 0) > (y[i] || 0)
  }
  return false
}

/** Reads ios/version.json from GitHub at most every 6 h. Never installs on its own. */
async function checkUpdate(state, force) {
  const u = state.update || {}
  if (!force && u.checkedAt && Date.now() - u.checkedAt < UPDATE_EVERY_H * 3600000) return
  try {
    const req = new Request(UPDATE_BASE + "version.json")
    req.timeoutInterval = 5
    const v = await req.loadJSON()
    state.update = { checkedAt: Date.now(), version: String(v.version || ""), notes: String(v.notes || "") }
  } catch (e) {
    state.update = Object.assign({}, u, { checkedAt: Date.now() })
  }
  saveState(state)
}

const updateReady = state => state.update && state.update.version && newer(state.update.version, VERSION)

async function installUpdate(state) {
  const req = new Request(UPDATE_BASE + "Tagesplan.js")
  req.timeoutInterval = 20
  const code = await req.loadString()
  const m = /const VERSION = "([\d.]+)"/.exec(code)
  // The last line must be there: a cut-off download would leave a broken script behind.
  const complete = code.trimEnd().endsWith("BadCredentials }")
  if (!m || !complete || !code.includes("meinbereich.dbkg.de") || !newer(m[1], VERSION)) {
    throw new Error("Die heruntergeladene Datei sieht nicht wie ein Tagesplan-Update aus.")
  }
  const path = module.filename
  let icloud = false
  try { icloud = FileManager.iCloud().isFileStoredIniCloud(path) } catch (e) {}
  const fm = icloud ? FileManager.iCloud() : FileManager.local()
  try {
    if (icloud) await fm.downloadFileFromiCloud(path)
    const old = fm.readString(path)
    if (old) fm.writeString(path.replace(/\.js$/, "") + ".bak.js", old)
  } catch (e) {}
  fm.writeString(path, code)
  return m[1]
}

// ---------------------------------------------------------------- widget

const font = (size, weight) => Font[(weight || "regular") + "RoundedSystemFont"](size)

function text(stack, s, size, weight, color, opacity) {
  const t = stack.addText(s)
  t.font = font(size, weight)
  t.textColor = new Color(color || C.ink)
  t.lineLimit = 1
  if (opacity !== undefined) t.textOpacity = opacity
  return t
}

function statusLine(state, view) {
  if (!creds()) return state.error || "Zum Anmelden tippen"
  if (state.error) return state.error
  if (updateReady(state)) return `Update ${state.update.version} – zum Installieren tippen`
  if (!state.at) return ""
  return "Stand " + hm(new Date(state.at)) + (view.hiddenCount ? ` · ${view.hiddenCount} ausgeblendet` : "")
}

function emptyText(state) {
  if (!creds()) return "Nicht angemeldet"
  if (!state.at) return "Noch kein Plan geladen"
  return "Keine Termine"
}

/** Rows that fit, starting one before the current row, so the current one stays in view. */
function rowWindow(view, max) {
  const cur = view.states.findIndex(s => s === "now" || s === "next")
  const firstOpen = cur >= 0 ? cur : view.states.findIndex(s => s !== "done")
  let start = firstOpen > 0 ? firstOpen - 1 : 0
  if (firstOpen < 0) start = Math.max(0, view.rows.length - max)
  start = Math.max(0, Math.min(start, view.rows.length - max))
  return { start, end: Math.min(view.rows.length, start + max) }
}

function headerBand(w, state, view, compact) {
  const h = w.addStack()
  h.layoutVertically()
  h.backgroundColor = new Color(C.yellow)
  h.setPadding(compact ? 8 : 10, 14, compact ? 7 : 9, 12)
  const top = h.addStack()
  top.layoutHorizontally()
  top.centerAlignContent()
  if (compact === "small") {
    const left = top.addStack()
    left.layoutVertically()
    text(left, relative(view.day).toUpperCase(), 9, "heavy", C.brown)
    text(left, shortDay(view.day), 15, "heavy")
  } else if (compact) {
    text(top, relative(view.day).toUpperCase(), 11, "heavy", C.brown)
    top.addSpacer(6)
    text(top, longDay(view.day), 15, "heavy")
  } else {
    const left = top.addStack()
    left.layoutVertically()
    text(left, relative(view.day).toUpperCase(), 10, "heavy", C.brown)
    text(left, longDay(view.day), 17, "heavy")
  }
  top.addSpacer(null)
  const st = statusLine(state, view)
  if (st) {
    const line = h.addStack()
    text(line, st, 10, "medium", C.brown).minimumScaleFactor = 0.7
    line.addSpacer(null)
  }
}

function row(w, e, st, i, height) {
  const marked = st === "now" || st === "next"
  const r = w.addStack()
  r.layoutHorizontally()
  r.centerAlignContent()
  r.size = new Size(0, height)
  r.backgroundColor = new Color(marked ? C.yellowSoft : i % 2 === 0 ? C.row1 : C.row2)
  const mark = r.addStack()
  mark.size = new Size(4, height)
  mark.backgroundColor = new Color(C.yellow, marked ? 1 : 0)
  r.addSpacer(8)
  const op = st === "done" ? 0.45 : 1
  const tm = r.addStack()
  tm.layoutVertically()
  tm.size = new Size(46, 0)
  text(tm, e.start || "–", 13, "heavy", C.ink, op).minimumScaleFactor = 0.8
  if (e.end) text(tm, e.end, 10, "medium", C.sub, op)
  r.addSpacer(6)
  const body = r.addStack()
  body.layoutVertically()
  const top = body.addStack()
  top.layoutHorizontally()
  top.centerAlignContent()
  text(top, e.title, 13, "bold", C.ink, op).minimumScaleFactor = 0.85
  top.addSpacer(null)
  if (marked) text(top, st === "now" ? "JETZT" : "ALS NÄCHSTES", 9, "heavy", C.tag)
  const sub = [e.place, e.note].filter(Boolean).join(" · ")
  if (sub) text(body, sub, 10.5, "regular", C.sub, op)
  r.addSpacer(10)
}

function emptyBox(w, s) {
  const b = w.addStack()
  b.layoutHorizontally()
  b.addSpacer(null)
  text(b, s, 13, "medium", C.sub)
  b.addSpacer(null)
}

function smallWidget(w, state, view) {
  w.setPadding(0, 0, 0, 0)
  headerBand(w, state, view, "small")
  const i = view.states.findIndex(s => s === "now" || s === "next")
  const body = w.addStack()
  body.layoutVertically()
  body.setPadding(8, 12, 8, 12)
  if (i < 0) {
    body.addSpacer(null)
    text(body, creds() && view.rows.length ? "Für heute fertig" : emptyText(state), 13, "bold", C.sub)
    body.addSpacer(null)
    return
  }
  const e = view.rows[i]
  text(body, view.states[i] === "now" ? "JETZT" : "ALS NÄCHSTES", 9, "heavy", C.tag)
  text(body, span(e) || "ohne Zeit", 15, "heavy")
  const t = text(body, e.title, 14, "bold")
  t.lineLimit = 2
  t.minimumScaleFactor = 0.8
  if (e.place) text(body, e.place, 11, "regular", C.sub)
  body.addSpacer(null)
  const rest = view.rows.length - i - 1
  if (rest > 0) text(body, rest === 1 ? "+1 weiterer Termin" : `+${rest} weitere Termine`, 10, "medium", C.sub)
}

/**
 * Widget height in points by screen height. Medium and small share one height; iOS does not
 * tell a script its widget size, so this follows Apple's widget size table.
 */
function widgetHeight(family) {
  const sh = Math.max(Device.screenSize().height, Device.screenSize().width)
  const [h, large] = sh <= 667 ? [148, 324] : sh <= 812 ? [155, 345] : sh <= 852 ? [158, 354]
    : sh <= 874 ? [162, 364] : [170, 382]
  // The tall iPhone widget covers three medium widgets and the two gaps between them.
  const phone = Math.min(Device.screenSize().height, Device.screenSize().width) < 500
  if (family === "extraLargePortrait" || (family === "extraLarge" && phone)) return 2 * large - h
  return family === "large" || family === "extraLarge" ? large : h
}

function listWidget(w, state, view, family) {
  const large = family === "large" || family === "extraLarge" || family === "extraLargePortrait"
  const rowHeight = large ? 36 : 34
  // Header, then rows; keep 16 pt for the "+N weitere" line.
  const max = Math.max(1, Math.floor((widgetHeight(family) - (large ? 64 : 46) - 16) / rowHeight))
  w.setPadding(0, 0, 0, 0)
  headerBand(w, state, view, large ? false : "medium")
  if (!view.rows.length) {
    w.addSpacer(null)
    emptyBox(w, emptyText(state))
    w.addSpacer(null)
    return
  }
  const { start, end } = rowWindow(view, max)
  for (let i = start; i < end; i++) row(w, view.rows[i], view.states[i], i, rowHeight)
  w.addSpacer(null)
  const more = view.rows.length - end
  if (more > 0) {
    const f = w.addStack()
    f.setPadding(0, 14, 6, 12)
    text(f, more === 1 ? "+1 weiterer Termin" : `+${more} weitere Termine`, 10, "medium", C.sub)
  }
}

function lockWidget(w, state, view, family) {
  const i = view.states.findIndex(s => s === "now" || s === "next")
  const e = i >= 0 ? view.rows[i] : null
  if (family === "accessoryInline") {
    w.addText(e ? [e.start, e.title].filter(Boolean).join(" ") : !creds() || !view.rows.length ? "Tagesplan: " + emptyText(state) : "Tagesplan: für heute fertig")
    return
  }
  if (family === "accessoryCircular") {
    w.addText(e ? e.start || "–" : "✓").font = Font.boldRoundedSystemFont(14)
    return
  }
  if (!e) {
    w.addText("Tagesplan").font = Font.boldRoundedSystemFont(13)
    w.addText(creds() && view.rows.length ? "Für heute fertig" : emptyText(state)).font = Font.regularRoundedSystemFont(12)
    return
  }
  w.addText((view.states[i] === "now" ? "Jetzt " : "") + (span(e) || "ohne Zeit")).font = Font.heavyRoundedSystemFont(13)
  const t = w.addText(e.title); t.font = Font.boldRoundedSystemFont(13); t.lineLimit = 1
  if (e.place) { const p = w.addText(e.place); p.font = Font.regularRoundedSystemFont(12); p.lineLimit = 1 }
}

function buildWidget(state, family) {
  const view = dayView(state)
  const w = new ListWidget()
  w.url = URLScheme.forRunningScript()
  if (family && family.startsWith("accessory")) {
    lockWidget(w, state, view, family)
  } else {
    w.backgroundColor = new Color(C.white)
    if (family === "small") smallWidget(w, state, view)
    else listWidget(w, state, view, family || "medium")
  }
  // iOS decides when widgets reload; ask for the next row change, a fetch at most 30 min away.
  const soon = new Date(Date.now() + 30 * 60000)
  const b = nextBoundary(view)
  w.refreshAfterDate = b < soon ? b : soon
  return w
}

// ---------------------------------------------------------------- app menu

async function ask(title, message, actions, cancel) {
  const a = new Alert()
  a.title = title
  if (message) a.message = message
  for (const x of actions) a.addAction(x)
  if (cancel) a.addCancelAction(cancel)
  return a.presentSheet()
}

async function info(title, message) {
  const a = new Alert()
  a.title = title
  a.message = message
  a.addAction("OK")
  await a.presentAlert()
}

async function loginFlow(state) {
  // The user may stay in the Keychain after the portal rejected the password.
  const prev = Keychain.contains(KEY_USER) ? Keychain.get(KEY_USER) : ""
  const a = new Alert()
  a.title = "Tagesplan anmelden"
  a.message = "Zugangsdaten vom Patientenportal „Mein Bereich“. Sie bleiben im Schlüsselbund auf diesem iPhone und gehen nur an das Portal."
  a.addTextField("E-Mail oder Benutzername", prev)
  a.addSecureTextField("Passwort", "")
  a.addAction("Anmelden")
  a.addCancelAction("Abbrechen")
  if (await a.presentAlert() === -1) return false
  const user = a.textFieldValue(0).trim(), pass = a.textFieldValue(1)
  if (!user || !pass) { await info("Anmeldung", "Bitte beides ausfüllen."); return false }
  try {
    const p = new Portal({ manual: state.redirects !== "system" })
    await p.login(user, pass)
    state.redirects = p.manual ? "manual" : "system"
  } catch (e) {
    await info("Anmeldung fehlgeschlagen", e instanceof Offline ? "Keine Verbindung zum Portal." : e.message)
    return false
  }
  // Another account: drop the cached plan and settings of the previous one.
  if (prev && prev.toLowerCase() !== user.toLowerCase()) Object.assign(state, { plan: [], at: 0, tryAt: 0, hidden: [], types: {} })
  Keychain.set(KEY_USER, user)
  Keychain.set(KEY_PASS, pass)
  state.error = null
  await refresh(state, { notify: false })
  return true
}

async function hideFlow(state) {
  for (;;) {
    const types = Object.entries(state.types)
      .map(([t, days]) => [t, Object.keys(days).length])
      .sort((a, b) => b[1] - a[1] || a[0].toLowerCase().localeCompare(b[0].toLowerCase()))
    if (!types.length) { await info("Termine ausblenden", "Noch keine Termine geladen."); return }
    const hidden = new Set(state.hidden)
    const labels = types.map(([t, n]) => `${hidden.has(t) ? "○ ausgeblendet:" : "● "} ${t} (${n} ${n === 1 ? "Tag" : "Tage"})`)
    const i = await ask("Termine ausblenden", "Tippen schaltet um. Ausgeblendete Termine fehlen im Widget, in Meldungen und Erinnerungen.", labels, "Fertig")
    if (i < 0) break
    const t = types[i][0]
    state.hidden = hidden.has(t) ? state.hidden.filter(x => x !== t) : state.hidden.concat([t])
    saveState(state)
  }
  await scheduleReminders(state)
}

async function remindFlow(state) {
  const labels = REMIND_CHOICES.map(m => (m === state.remind ? "✓ " : "") + (m ? `${m} Minuten vorher` : "Aus"))
  const i = await ask("Erinnerung vor Terminen", "Eine Mitteilung vor jedem sichtbaren Termin.", labels, "Abbrechen")
  if (i < 0) return
  state.remind = REMIND_CHOICES[i]
  saveState(state)
  await scheduleReminders(state)
}

async function updateFlow(state) {
  const u = state.update
  const a = new Alert()
  a.title = `Update auf ${u.version}`
  a.message = (u.notes ? u.notes + "\n\n" : "") + "Lädt die neue Version des Skripts von GitHub und ersetzt dieses Skript."
  a.addAction("Installieren")
  a.addCancelAction("Später")
  if (await a.presentAlert() === -1) return
  try {
    const v = await installUpdate(state)
    await info("Update installiert", `Version ${v} ist drin. Skript bitte einmal schließen und neu starten.`)
    Script.complete()
    return "done"
  } catch (e) {
    await info("Update fehlgeschlagen", e.message || String(e))
  }
}

async function appMenu() {
  let state = loadState()
  if (!creds()) {
    if (!await loginFlow(state)) return
    state = loadState()
    await info("Angemeldet", "Jetzt das Widget hinzufügen:\n\n1. Auf dem Home-Bildschirm lange auf eine freie Stelle drücken.\n2. Oben links „Bearbeiten“ → „Widget hinzufügen“.\n3. „Scriptable“ wählen, Größe wählen, hinzufügen.\n4. Das neue Widget lange drücken → „Widget bearbeiten“ → bei „Script“ „Tagesplan“ wählen.")
  } else {
    state = await refresh(state)
    // The portal rejected the stored password: ask for it again right away.
    if (!creds()) { if (!await loginFlow(state)) return; state = loadState() }
  }
  await checkUpdate(state, true)
  for (;;) {
    const view = dayView(state)
    const actions = ["Plan ansehen", "Jetzt aktualisieren", "Termine ausblenden",
      `Erinnerung: ${state.remind ? state.remind + " Min vorher" : "aus"}`]
    if (updateReady(state)) actions.push(`Update auf ${state.update.version} installieren`)
    actions.push("Abmelden")
    const i = await ask(`Tagesplan · ${relative(view.day)}, ${longDay(view.day)}`,
      statusLine(state, view) + `\nVersion ${VERSION}. Inoffiziell, ohne Gewähr. Verbindlich ist dein Papierplan.`,
      actions, "Schließen")
    if (i < 0) break
    const pick = actions[i]
    if (pick === "Plan ansehen") await buildWidget(state, "large").presentLarge()
    else if (pick === "Jetzt aktualisieren") {
      state = await refresh(state)
      if (!creds()) { if (!await loginFlow(state)) return; state = loadState() }
    }
    else if (pick === "Termine ausblenden") await hideFlow(state)
    else if (pick.startsWith("Erinnerung")) await remindFlow(state)
    else if (pick.startsWith("Update")) { if (await updateFlow(state) === "done") return }
    else if (pick === "Abmelden") {
      const a = new Alert()
      a.title = "Abmelden?"
      a.message = "Zugangsdaten, gespeicherter Plan und Einstellungen werden von diesem iPhone gelöscht."
      a.addDestructiveAction("Abmelden")
      a.addCancelAction("Abbrechen")
      if (await a.presentAlert() === 0) {
        if (Keychain.contains(KEY_USER)) Keychain.remove(KEY_USER)
        forgetPassword()
        const remind = state.remind
        state = loadState()
        Object.assign(state, { plan: [], at: 0, error: null, hidden: [], types: {}, remind })
        saveState(state)
        await scheduleReminders(state)
        return
      }
    }
  }
}

// ---------------------------------------------------------------- main

async function widgetRun() {
  let state = loadState()
  const last = Math.max(state.at || 0, state.tryAt || 0)
  const t0 = Date.now()
  // iOS gives a widget run limited time; keep the whole login and fetch well inside it.
  if (creds() && Date.now() - last > FETCH_EVERY_MIN * 60000) state = await refresh(state, { budget: 20 })
  if (Date.now() - t0 < 10000) await checkUpdate(state, false)
  Script.setWidget(buildWidget(state, config.widgetFamily))
}

async function main() {
  if (config.runsInWidget || config.runsInAccessoryWidget) await widgetRun()
  else if (config.runsInApp) await appMenu()
  else await widgetRun()
  Script.complete()
}

// The test harness sets __TAGESPLAN_LIB__ to load the functions without running them.
if (typeof __TAGESPLAN_LIB__ === "undefined") await main()
else module.exports = { Portal, parsePlan, merge, diff, changeMessage, dayView, pickDay, buildWidget, refresh, loadState, saveState, rowWindow, absolute, newer, BadCredentials }
