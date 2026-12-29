// Run: node --test ios/test/   (offline, uses a fake portal)
import test from "node:test"
import assert from "node:assert/strict"
import fs from "node:fs"
import os from "node:os"
import path from "node:path"
import { makeEnv, run } from "./shim.mjs"

const NOW = "2030-01-07T10:15:00"   // a Monday, local time
const DAY = "07.01.2030"

const tmp = () => fs.mkdtempSync(path.join(os.tmpdir(), "tagesplan-"))

function entry(start, end, title, ort = "Raum 1", extra = {}) {
  return { startDate: DAY, startTime: start, endTime: end, bezeichnung: title, ort, behandlerNachname: "Muster", behandlerGeschlecht: "W", terminBeschreibung: null, ohneZeit: false, ...extra }
}

/** Fake Laravel + Inertia portal: session rotates on login, errors flash through a redirect. */
function fakePortal({ user = "a@b.de", pass = "pw", plan = () => [] } = {}) {
  const state = { sessions: new Set(), flash: new Map(), logins: 0 }
  let n = 0
  const cookie = h => Object.fromEntries((h.Cookie || "").split("; ").filter(Boolean).map(s => s.split("=")))
  const fetchImpl = async (url, { method, headers, body }) => {
    const p = new URL(url).pathname
    const c = cookie(headers)
    const newSession = () => { const s = "s" + ++n; return s }
    if (p === "/" && method === "GET" && !headers["X-Inertia"]) {
      const s = newSession()
      return { status: 200, headers: {}, setCookies: [`XSRF-TOKEN=tok%3D${s}; path=/`, `portal_session=${s}; path=/; httponly`],
        text: `<html><script data-page="app" type="application/json">{"component":"Auth/Login","version":"v42"}</script></html>` }
    }
    if (p === "/" && method === "POST") {
      state.logins++
      assert.equal(headers["X-Inertia-Version"], "v42")
      assert.equal(headers["X-XSRF-TOKEN"], "tok=" + c.portal_session)
      const b = JSON.parse(body)
      if (b.username === user && b.password === pass) {
        const s = newSession(); state.sessions.add(s)
        return { status: 302, headers: { location: url.replace(/\/$/, "") + "/dashboard" }, setCookies: [`portal_session=${s}; path=/`, `XSRF-TOKEN=tok%3D${s}; path=/`], text: "" }
      }
      state.flash.set(c.portal_session, true)
      return { status: 302, headers: { location: "/" }, setCookies: [], text: "" }
    }
    if (p === "/" && method === "GET") {
      const errors = state.flash.get(c.portal_session) ? { username: "Diese Kombination aus Zugangsdaten wurde nicht gefunden." } : {}
      return { status: 200, headers: {}, setCookies: [], text: JSON.stringify({ component: "Auth/Login", props: { errors } }) }
    }
    if (p === "/dashboard") return { status: 200, headers: {}, setCookies: [], text: JSON.stringify({ component: "Dashboard", props: { errors: {} } }) }
    if (p === "/mein-therapieplan") {
      if (!state.sessions.has(c.portal_session)) return { status: 200, headers: {}, setCookies: [], text: JSON.stringify({ component: "Auth/Login", props: {} }) }
      const list = plan()
      return { status: 200, headers: {}, setCookies: [], text: JSON.stringify({ component: "TherapyPlan", props: { entries: list.length ? { [DAY]: list } : [] } }) }
    }
    return { status: 404, headers: {}, setCookies: [], text: "" }
  }
  return { fetchImpl, state }
}

const creds = { "tagesplan.user": "a@b.de", "tagesplan.pass": "pw" }
const e = (start, end, title, place = "Raum 1", date = "2030-01-07") => ({ date, start, end, title, place, note: "" })

test("change messages match the Android wording", async () => {
  const lib = await run(makeEnv({ now: NOW, dir: tmp() }), { lib: true })
  const msg = (old, now) => lib.changeMessage(lib.diff(old, now, "2030-01-07", new Set()), now, new Set(), () => "Heute")
  const group = e("09:00", "10:30", "Therap. Gruppe"), sport = e("11:00", "12:00", "Sport", "Halle")
  assert.deepEqual(msg([group, sport], [sport]), { title: "Termin entfällt: Heute", body: "Entfällt: 09:00–10:30 Therap. Gruppe · Raum 1" })
  assert.equal(msg([e("09:00", "10:00", "A"), e("11:00", "", "B", "")], []).body,
    "Entfällt: 09:00–10:00 A · Raum 1\nEntfällt: 11:00 B\nKeine Termine mehr an diesem Tag")
  assert.equal(msg([e("09:00", "10:00", "A")], [e("13:00", "14:00", "A")]).body, "Verschoben: A 09:00–10:00 → 13:00–14:00 · Raum 1")
  assert.equal(msg([e("09:00", "10:00", "A")], [e("09:00", "10:00", "A", "Raum 2")]).body, "Geändert: 09:00–10:00 A · Raum 2 (vorher Raum 1)")
  assert.equal(msg([e("08:00", "09:00", "X")], [e("08:00", "09:00", "X")]), null)
  assert.equal(msg([], [e("08:00", "09:00", "A", "Raum 1", "2030-01-08")]).title, "Neuer Plan: Heute")
})

test("parser reads the portal shape", async () => {
  const lib = await run(makeEnv({ now: NOW, dir: tmp() }), { lib: true })
  const list = lib.parsePlan({ props: { entries: { [DAY]: [
    entry("2030-01-07T09:00:00", "2030-01-07T10:30:00", "Therap. Gruppe,", "Raum 2"),
    entry("", "", "Vitalzeichen", null, { ohneZeit: true, behandlerNachname: null, terminBeschreibung: "nüchtern" }),
  ] } } })
  assert.deepEqual(list, [
    { date: "2030-01-07", start: "", end: "", title: "Vitalzeichen", place: "", note: "nüchtern" },
    { date: "2030-01-07", start: "09:00", end: "10:30", title: "Therap. Gruppe", place: "Raum 2", note: "Fr. Muster" },
  ])
})

test("day view marks done, now and next", async () => {
  const lib = await run(makeEnv({ now: NOW, dir: tmp() }), { lib: true })
  const v = lib.dayView({ plan: [e("08:00", "08:30", "A"), e("10:00", "11:30", "B"), e("13:00", "14:00", "C"), e("13:00", "14:00", "D", "", "2030-01-08")], hidden: [] })
  assert.equal(v.day, "2030-01-07")
  assert.deepEqual(v.states, ["done", "now", "later"])
  const late = await run(makeEnv({ now: "2030-01-07T20:00:00", dir: tmp() }), { lib: true })
  const v2 = late.dayView({ plan: [e("08:00", "08:30", "A"), e("13:00", "14:00", "D", "", "2030-01-08")], hidden: [] })
  assert.equal(v2.day, "2030-01-08")
  assert.deepEqual(v2.states, ["next"])
})

test("widget run logs in, keeps the rotated session cookie, notifies on change", async () => {
  const dir = tmp()
  let plan = [entry("09:00", "10:30", "Gruppe"), entry("13:00", "14:00", "Sport", "Halle")]
  const portal = fakePortal({ plan: () => plan })
  let env = makeEnv({ now: NOW, dir, fetchImpl: portal.fetchImpl, keychain: creds })
  await run(env)
  assert.ok(env.out.widget, "widget set")
  assert.equal(env.notes.delivered.length, 0, "no notification on first load")
  const st = JSON.parse(fs.readFileSync(path.join(dir, "tagesplan", "state.json"), "utf8"))
  assert.equal(st.plan.length, 2)
  assert.equal(st.error, null)

  // Within 15 minutes: render from cache, no login.
  env = makeEnv({ now: "2030-01-07T10:20:00", dir, fetchImpl: portal.fetchImpl, keychain: creds })
  await run(env)
  assert.equal(portal.state.logins, 1)

  plan = [entry("09:00", "10:30", "Gruppe")]
  env = makeEnv({ now: "2030-01-07T10:40:00", dir, fetchImpl: portal.fetchImpl, keychain: creds })
  await run(env)
  assert.equal(portal.state.logins, 2)
  assert.deepEqual(env.notes.delivered.map(n => [n.title, n.body]), [["Termin entfällt: Heute, Mo. 07.01.", "Entfällt: 13:00–14:00 Sport · Halle"]])
})

test("rejected password is forgotten and shown in the widget", async () => {
  const dir = tmp()
  const portal = fakePortal({ pass: "other" })
  const env = makeEnv({ now: NOW, dir, fetchImpl: portal.fetchImpl, keychain: creds })
  await run(env)
  assert.equal(env.keychain["tagesplan.pass"], undefined)
  assert.equal(env.keychain["tagesplan.user"], "a@b.de")
  const st = JSON.parse(fs.readFileSync(path.join(dir, "tagesplan", "state.json"), "utf8"))
  assert.match(st.error, /bitte neu anmelden/)
})

test("offline keeps the cached plan", async () => {
  const dir = tmp()
  fs.mkdirSync(path.join(dir, "tagesplan"))
  fs.writeFileSync(path.join(dir, "tagesplan", "state.json"), JSON.stringify({ plan: [e("13:00", "14:00", "C")], at: new Date("2030-01-07T08:00:00").getTime() }))
  const env = makeEnv({ now: NOW, dir, fetchImpl: async () => { throw new Error("The Internet connection appears to be offline.") }, keychain: creds })
  await run(env)
  const st = JSON.parse(fs.readFileSync(path.join(dir, "tagesplan", "state.json"), "utf8"))
  assert.equal(st.plan.length, 1)
  assert.equal(st.error, "Keine Verbindung · Stand 08:00")
})

test("reminders: one pending notification per visible appointment ahead", async () => {
  const dir = tmp()
  fs.mkdirSync(path.join(dir, "tagesplan"))
  fs.writeFileSync(path.join(dir, "tagesplan", "state.json"), JSON.stringify({
    plan: [e("08:00", "09:00", "A"), e("13:00", "14:00", "B"), e("15:00", "16:00", "Vitalzeichen")],
    at: new Date("2030-01-07T10:10:00").getTime(), remind: 10, hidden: ["Vitalzeichen"],
  }))
  const portal = fakePortal({ plan: () => [entry("08:00", "09:00", "A"), entry("13:00", "14:00", "B"), entry("15:00", "16:00", "Vitalzeichen")] })
  const env = makeEnv({ now: "2030-01-07T10:30:00", dir, fetchImpl: portal.fetchImpl, keychain: creds })
  await run(env)
  assert.deepEqual(env.notes.pending.map(n => [n.title, n.body]), [["In 10 Min: B", "13:00–14:00 · Raum 1 · Fr. Muster"]])
  assert.equal(new Date(env.notes.pending[0].at).getHours(), 12)
})

test("app: login flow stores credentials, logout wipes them", async () => {
  const dir = tmp()
  const portal = fakePortal({ plan: () => [entry("13:00", "14:00", "B")] })
  let env = makeEnv({ now: NOW, dir, fetchImpl: portal.fetchImpl, runsInApp: true,
    alerts: [{ pick: 0, fields: ["a@b.de", "pw"] }, 0, -1] })
  await run(env)
  assert.equal(env.keychain["tagesplan.pass"], "pw")
  env = makeEnv({ now: NOW, dir, fetchImpl: portal.fetchImpl, runsInApp: true, keychain: env.keychain, alerts: ["Abmelden", 0] })
  await run(env)
  assert.equal(env.keychain["tagesplan.pass"], undefined)
  assert.equal(env.keychain["tagesplan.user"], undefined)
  const st = JSON.parse(fs.readFileSync(path.join(dir, "tagesplan", "state.json"), "utf8"))
  assert.equal(st.plan.length, 0)
})

const readState = dir => JSON.parse(fs.readFileSync(path.join(dir, "tagesplan", "state.json"), "utf8"))
const seed = (dir, st) => { fs.mkdirSync(path.join(dir, "tagesplan"), { recursive: true }); fs.writeFileSync(path.join(dir, "tagesplan", "state.json"), JSON.stringify(st)) }

test("merge keeps earlier fetched future days, replaces a fetched day, drops past days", async () => {
  const lib = await run(makeEnv({ now: NOW, dir: tmp() }), { lib: true })
  const old = [e("09:00", "10:00", "Past", "", "2030-01-06"), e("09:00", "10:00", "Old", "", "2030-01-07"),
    e("09:00", "10:00", "Future", "", "2030-01-09"), e("11:00", "12:00", "Other", "", "2030-01-08")]
  const fresh = [e("13:00", "14:00", "New", "", "2030-01-08")]
  const m = lib.merge(old, fresh, "2030-01-07", true)
  assert.deepEqual(m.map(x => x.title), ["Old", "New", "Future"])
  // empty answer without TherapyPlan flag keeps today
  assert.deepEqual(lib.merge(old, [], "2030-01-07", false).map(x => x.title), ["Old", "Other", "Future"])
})

test("empty TherapyPlan answer clears today but keeps future days", async () => {
  const dir = tmp()
  seed(dir, { plan: [e("13:00", "14:00", "B"), e("09:00", "10:00", "F", "", "2030-01-09")], at: new Date("2030-01-07T08:00:00").getTime() })
  const portal = fakePortal({ plan: () => [] })
  const env = makeEnv({ now: NOW, dir, fetchImpl: portal.fetchImpl, keychain: creds })
  await run(env)
  const st = readState(dir)
  assert.deepEqual(st.plan.map(x => x.title), ["F"])
  assert.equal(st.error, null)
})

test("hidden titles do not trigger change notifications", async () => {
  const dir = tmp()
  seed(dir, { plan: [{ ...e("08:00", "09:00", "A"), note: "Fr. Muster" }, e("15:00", "16:00", "Vitalzeichen")], at: new Date("2030-01-07T08:00:00").getTime(), hidden: ["Vitalzeichen"] })
  const portal = fakePortal({ plan: () => [entry("08:00", "09:00", "A")] })
  const env = makeEnv({ now: NOW, dir, fetchImpl: portal.fetchImpl, keychain: creds })
  await run(env)
  assert.equal(portal.state.logins, 1)
  assert.equal(readState(dir).plan.length, 1)
  assert.deepEqual(env.notes.delivered, [])
})

test("logout keeps the reminder setting", async () => {
  const dir = tmp()
  seed(dir, { plan: [e("13:00", "14:00", "B")], at: new Date("2030-01-07T10:10:00").getTime(), remind: 10 })
  const env = makeEnv({ now: NOW, dir, runsInApp: true, keychain: { ...creds }, alerts: ["Abmelden", 0],
    fetchImpl: async () => { throw new Error("offline") } })
  await run(env)
  assert.equal(env.keychain["tagesplan.pass"], undefined)
  const st = readState(dir)
  assert.equal(st.remind, 10)
  assert.equal(st.plan.length, 0)
  assert.equal(env.notes.pending.length, 0)
})

test("widget families build without throwing", async () => {
  const plan = [e("08:00", "08:30", "A", "R1"), e("10:00", "11:30", "B", "R2"), e("13:00", "14:00", "C", "R3"), e("15:00", "16:00", "D"), e("16:00", "17:00", "E"), e("17:00", "18:00", "F")]
  for (const family of ["small", "medium", "large"]) for (const se of [false, true]) for (const st of [{ plan, at: new Date("2030-01-07T10:05:00").getTime() }, { plan: [] }]) {
    const dir = tmp(); seed(dir, st)
    const env = makeEnv({ now: NOW, dir, family, screenHeight: se ? 667 : 932, keychain: creds, fetchImpl: async () => { throw new Error("offline") } })
    await run(env)
    assert.ok(env.out.widget, `${family} se=${se}`)
  }
  const env = makeEnv({ now: NOW, dir: tmp(), family: "small", keychain: {} })
  await run(env)
  assert.ok(env.out.widget, "not logged in")
})

test("429 on login keeps the error and does NOT forget the password", async () => {
  const dir = tmp()
  const portal = fakePortal()
  const fetchImpl = async (url, o) => o.method === "POST" ? { status: 429, headers: {}, setCookies: [], text: "" } : portal.fetchImpl(url, o)
  const env = makeEnv({ now: NOW, dir, fetchImpl, keychain: { ...creds } })
  await run(env)
  assert.equal(env.keychain["tagesplan.pass"], "pw")
  assert.equal(env.keychain["tagesplan.user"], "a@b.de")
  assert.match(readState(dir).error, /Zu viele Versuche/)
})

test("a failed login is not retried on every widget reload", async () => {
  const dir = tmp()
  let calls = 0
  const down = async () => { calls++; return { status: 503, headers: {}, setCookies: [], text: "" } }
  await run(makeEnv({ now: NOW, dir, fetchImpl: down, keychain: creds }))
  const first = calls
  assert.ok(first > 0)
  await run(makeEnv({ now: "2030-01-07T10:20:00", dir, fetchImpl: down, keychain: creds }))
  assert.equal(calls, first, "no second login within 15 minutes")
  await run(makeEnv({ now: "2030-01-07T10:35:00", dir, fetchImpl: down, keychain: creds }))
  assert.ok(calls > first, "retried after 15 minutes")
})

test("redirects to another host are not followed", async () => {
  const dir = tmp()
  const hosts = []
  const evil = async (url) => {
    const host = new URL(url).host
    hosts.push(host)
    if (host !== "meinbereich.dbkg.de") return { status: 404, headers: {}, setCookies: [], text: "" }
    return { status: 302, headers: { location: "https://example.org/x" }, setCookies: [], text: "" }
  }
  await run(makeEnv({ now: NOW, dir, fetchImpl: evil, keychain: creds }))
  assert.ok(!hosts.includes("example.org"))
  assert.match(readState(dir).error, /Weiterleitung/)
})

test("round 2: no-end entry keeps its day during the start minute; later day marks first timed row", async () => {
  const lib = await run(makeEnv({ now: "2030-01-07T14:00:30", dir: tmp() }), { lib: true })
  assert.equal(lib.pickDay([e("14:00", "", "A"), e("09:00", "10:00", "B", "", "2030-01-08")]), "2030-01-07")
  const late = await run(makeEnv({ now: "2030-01-07T20:00:00", dir: tmp() }), { lib: true })
  const v = late.dayView({ plan: [e("", "", "Hinweis", "", "2030-01-08"), e("09:00", "10:00", "B", "", "2030-01-08")], hidden: [] })
  assert.deepEqual(v.states, ["later", "next"])
})

test("round 2: login as another user after a rejected password drops the old cache", async () => {
  const dir = tmp()
  seed(dir, { plan: [e("13:00", "14:00", "Alt")], at: new Date("2030-01-07T08:00:00").getTime(), hidden: ["X"], types: { Alt: { "2030-01-07": 1 } } })
  const portal = fakePortal({ user: "neu@b.de", plan: () => [entry("15:00", "16:00", "Neu")] })
  const env = makeEnv({ now: NOW, dir, fetchImpl: portal.fetchImpl, runsInApp: true, keychain: { "tagesplan.user": "alt@b.de" },
    alerts: [{ pick: 0, fields: ["neu@b.de", "pw"] }, 0, -1] })
  await run(env)
  const st = readState(dir)
  assert.deepEqual(st.plan.map(x => x.title), ["Neu"])
  assert.deepEqual(st.hidden, [])
  assert.equal(env.notes.delivered.length, 0)
})

test("round 2: refused notifications do not break the widget run", async () => {
  const dir = tmp()
  seed(dir, { plan: [e("13:00", "14:00", "A")], at: new Date("2030-01-07T08:00:00").getTime(), remind: 10 })
  const portal = fakePortal({ plan: () => [entry("15:00", "16:00", "B")] })
  const env = makeEnv({ now: NOW, dir, fetchImpl: portal.fetchImpl, keychain: creds })
  env.globals.Notification.prototype.schedule = async () => { throw new Error("not allowed") }
  env.globals.Notification.allPending = async () => { throw new Error("not allowed") }
  await run(env)
  assert.ok(env.out.widget)
  assert.equal(readState(dir).error, null)
})

test("round 2: relative redirect from the sign-on host stays on that host", async () => {
  const lib = await run(makeEnv({ now: NOW, dir: tmp() }), { lib: true })
  const from = "https://auth.dbkg.de/sso/attach?x=1"
  assert.equal(lib.absolute("/login?a=b", from), "https://auth.dbkg.de/login?a=b")
  assert.equal(lib.absolute("next", from), "https://auth.dbkg.de/sso/next")
  assert.equal(lib.absolute("?y=2", from), "https://auth.dbkg.de/sso/attach?y=2")
  assert.equal(lib.absolute("https://meinbereich.dbkg.de/", from), "https://meinbereich.dbkg.de/")
  assert.equal(lib.absolute("//meinbereich.dbkg.de/x", from), "https://meinbereich.dbkg.de/x")
  assert.equal(lib.absolute("/", "https://auth.dbkg.de?command=attach"), "https://auth.dbkg.de/")
})

test("round 2: if stopping redirects fails on the phone, login falls back to system redirects and remembers it", async () => {
  const dir = tmp()
  const portal = fakePortal({ plan: () => [entry("13:00", "14:00", "B")] })
  await run(makeEnv({ now: NOW, dir, fetchImpl: portal.fetchImpl, keychain: creds, redirectStopThrows: "bare" }))
  const st = readState(dir)
  assert.equal(st.error, null)
  assert.equal(st.redirects, "system")
  // Error that still carries the 30x response: manual mode keeps working.
  const dir2 = tmp()
  await run(makeEnv({ now: NOW, dir: dir2, fetchImpl: portal.fetchImpl, keychain: creds, redirectStopThrows: true }))
  assert.equal(readState(dir2).redirects, "manual")
  assert.equal(readState(dir2).error, null)
  assert.deepEqual(st.plan.map(x => x.title), ["B"])
})

test("tall portrait widget shows nine appointments without a rest line; large shows seven", async () => {
  const plan = Array.from({ length: 9 }, (_, i) => e(`${11 + i}:00`, `${11 + i}:45`, `Termin ${i + 1}`))
  const texts = n => [n.text, ...(n.children || []).flatMap(texts)].filter(Boolean)
  for (const [family, shown, rest] of [["extraLargePortrait", 9, false], ["extraLarge", 9, false], ["large", 7, true]]) {
    const dir = tmp(); fs.mkdirSync(path.join(dir, "tagesplan"))
    fs.writeFileSync(path.join(dir, "tagesplan", "state.json"), JSON.stringify({ plan, at: new Date("2030-01-07T10:05:00").getTime() }))
    const env = makeEnv({ now: NOW, dir, family, screenHeight: 852, keychain: creds, fetchImpl: async () => { throw new Error("offline") } })
    await run(env)
    const all = texts(env.out.widget)
    assert.equal(all.filter(t => /^Termin \d/.test(t)).length, shown, family)
    assert.equal(all.some(t => t.includes("weitere Termine")), rest, family)
  }
})
