// Minimal stand-in for the Scriptable APIs that Tagesplan.js uses, so the script can run
// under Node: networking, Keychain, files, notifications, alerts and the widget tree.
// render() turns a widget tree into HTML that approximates the iOS layout for screenshots.
import fs from "node:fs"
import path from "node:path"

const AsyncFunction = Object.getPrototypeOf(async function () {}).constructor
const SCRIPT = path.join(path.dirname(new URL(import.meta.url).pathname), "..", "Tagesplan.js")

export function fakeDate(nowIso) {
  const RealDate = Date
  const base = new RealDate(nowIso).getTime()
  const start = RealDate.now()
  class FakeDate extends RealDate {
    constructor(...a) { if (a.length) super(...a); else super(base + (RealDate.now() - start)) }
    static now() { return base + (RealDate.now() - start) }
  }
  return FakeDate
}

/** fetchImpl(url, {method, headers, body}) -> {status, headers: {k: v}, setCookies: [..], text} */
export function liveFetch() {
  return async (url, opts) => {
    const r = await fetch(url, { method: opts.method, headers: opts.headers, body: opts.body, redirect: "manual" })
    const headers = {}
    r.headers.forEach((v, k) => { headers[k] = v })
    return { status: r.status, headers, setCookies: r.headers.getSetCookie(), text: await r.text() }
  }
}

export function makeEnv({ now, fetchImpl, dir, family = "medium", runsInApp = false, alerts = [], keychain = {}, log = [], screenHeight = 932, redirectStopThrows = false }) {
  const notes = { delivered: [], pending: [] }
  const requests = []
  // iOS's own cookie store: used when the script sets no Cookie header (system redirect mode).
  const systemJar = {}

  class Request {
    constructor(url) { this.url = url; this.method = "GET"; this.headers = {}; this.body = null; this.onRedirect = undefined }
    async loadString() {
      let url = this.url, method = this.method, body = this.body
      for (;;) {
        const headers = { ...this.headers }
        if (!headers.Cookie && Object.keys(systemJar).length) headers.Cookie = Object.entries(systemJar).map(([k, v]) => `${k}=${v}`).join("; ")
        requests.push({ url, method, headers, body })
        const r = await fetchImpl(url, { method, headers, body })
        this.response = {
          statusCode: r.status, headers: r.headers, url,
          cookies: (r.setCookies || []).map(c => { const [nv] = c.split(";"); const i = nv.indexOf("="); return { name: nv.slice(0, i).trim(), value: nv.slice(i + 1).trim() } }),
        }
        for (const c of this.response.cookies) systemJar[c.name] = c.value
        const loc = r.headers && (r.headers.location || r.headers.Location)
        if (r.status >= 300 && r.status < 400 && loc && this.onRedirect && redirectStopThrows) {
          if (redirectStopThrows === "bare") this.response = undefined
          throw new Error("redirect cancelled")
        }
        if (r.status >= 300 && r.status < 400 && loc && this.onRedirect === undefined) {
          url = new URL(loc, url).toString(); method = "GET"; body = null; continue
        }
        return r.text
      }
    }
    async loadJSON() { return JSON.parse(await this.loadString()) }
  }

  const kc = { ...keychain }
  const Keychain = {
    contains: k => k in kc, get: k => { if (!(k in kc)) throw new Error("no key " + k); return kc[k] },
    set: (k, v) => { kc[k] = v }, remove: k => { delete kc[k] },
  }

  const fmObj = {
    libraryDirectory: () => dir, documentsDirectory: () => dir,
    joinPath: (a, b) => path.join(a, b), fileExists: p => fs.existsSync(p),
    createDirectory: p => fs.mkdirSync(p, { recursive: true }),
    readString: p => fs.readFileSync(p, "utf8"), writeString: (p, s) => fs.writeFileSync(p, s),
    isFileStoredIniCloud: () => false, downloadFileFromiCloud: async () => {},
  }
  const FileManager = { local: () => fmObj, iCloud: () => fmObj }

  class Notification {
    constructor() { this.identifier = "n" + Math.random() }
    setTriggerDate(d) { this.triggerDate = d }
    async schedule() {
      const rec = { identifier: this.identifier, title: this.title, body: this.body, at: this.triggerDate ? new Date(this.triggerDate).toISOString() : null }
      if (this.triggerDate) { notes.pending = notes.pending.filter(n => n.identifier !== rec.identifier); notes.pending.push(rec) } else notes.delivered.push(rec)
    }
    static async allPending() { return notes.pending.slice() }
    static async removePending(ids) { notes.pending = notes.pending.filter(n => !ids.includes(n.identifier)) }
  }

  class Node { constructor(kind) { this.kind = kind; this.children = []; this.vertical = kind === "widget" } }
  class WidgetText extends Node { constructor(t) { super("text"); this.text = t; this.lineLimit = 0 } }
  class WidgetStack extends Node {
    constructor() { super("stack"); this.vertical = false; this.align = "center" }
    layoutVertically() { this.vertical = true } layoutHorizontally() { this.vertical = false }
    centerAlignContent() { this.align = "center" } topAlignContent() { this.align = "flex-start" } bottomAlignContent() { this.align = "flex-end" }
    setPadding(t, l, b, r) { this.padding = [t, l, b, r] }
    addText(t) { const n = new WidgetText(t); this.children.push(n); return n }
    addStack() { const n = new WidgetStack(); this.children.push(n); return n }
    addSpacer(len) { const n = new Node("spacer"); n.len = len; this.children.push(n); return n }
  }
  class ListWidget extends WidgetStack {
    constructor() { super(); this.kind = "widget"; this.vertical = true; this.padding = [16, 16, 16, 16] }
    async presentLarge() { log.push("presentLarge") }
  }
  class Color { constructor(hex, alpha = 1) { this.hex = hex; this.alpha = alpha } }
  class Size { constructor(w, h) { this.width = w; this.height = h } }
  const f = w => s => ({ size: s, weight: w })
  const Font = {
    regularRoundedSystemFont: f(400), mediumRoundedSystemFont: f(500), semiboldRoundedSystemFont: f(600),
    boldRoundedSystemFont: f(700), heavyRoundedSystemFont: f(800),
  }

  class Alert {
    constructor() { this.fields = []; this.actions = [] }
    addTextField(p, v) { this.fields.push(v || "") } addSecureTextField(p, v) { this.fields.push(v || "") }
    addAction(a) { this.actions.push(a) } addDestructiveAction(a) { this.actions.push(a) } addCancelAction(a) { this.cancel = a }
    textFieldValue(i) { return this.fields[i] }
    async present() {
      log.push({ alert: this.title, message: this.message, actions: this.actions })
      const next = alerts.shift()
      if (next === undefined) return -1
      if (typeof next === "object") { this.fields = next.fields; return next.pick }
      return typeof next === "string" ? this.actions.findIndex(a => a.startsWith(next)) : next
    }
    presentAlert() { return this.present() } presentSheet() { return this.present() }
  }

  const out = { widget: null }
  const globals = {
    Request, Keychain, FileManager, Notification, ListWidget, Color, Size, Font, Alert,
    URLScheme: { forRunningScript: () => "scriptable:///run/Tagesplan" },
    Script: { setWidget: w => { out.widget = w }, complete: () => {} },
    config: { runsInWidget: !runsInApp, runsInApp, runsInAccessoryWidget: family.startsWith("accessory"), widgetFamily: runsInApp ? null : family },
    args: { widgetParameter: null, queryParameters: {} },
    Date: now ? fakeDate(now) : Date,
    Device: { screenSize: () => new Size(430, screenHeight) },
  }
  return { globals, notes, requests, out, keychain: kc, log }
}

export async function run(env, { lib = false } = {}) {
  const src = fs.readFileSync(SCRIPT, "utf8")
  const module = { filename: "/tmp/Tagesplan.js", exports: {} }
  const g = { ...env.globals, module }
  const names = Object.keys(g)
  if (lib) names.push("__TAGESPLAN_LIB__")
  const fn = new AsyncFunction(...names, src)
  await fn(...Object.values(g), ...(lib ? [true] : []))
  return module.exports
}

// ---- rendering

const esc = s => String(s).replace(/[&<>]/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;" }[c]))
const rgba = c => { const h = c.hex.replace("#", ""); return `rgba(${parseInt(h.slice(0, 2), 16)},${parseInt(h.slice(2, 4), 16)},${parseInt(h.slice(4, 6), 16)},${c.alpha})` }

function node(n, parentVertical) {
  if (n.kind === "spacer") {
    return n.len == null ? `<div style="flex:1 1 0"></div>` : `<div style="flex:none;${parentVertical ? "height" : "width"}:${n.len}px"></div>`
  }
  if (n.kind === "text") {
    const st = [`font-size:${n.font ? n.font.size : 15}px`, `font-weight:${n.font ? n.font.weight : 400}`,
      `color:${n.textColor ? rgba(n.textColor) : "#000"}`, `opacity:${n.textOpacity ?? 1}`, "min-width:0", "flex:none", "line-height:1.2"]
    if (n.lineLimit === 1) st.push("white-space:nowrap;overflow:hidden;text-overflow:ellipsis;flex-shrink:1")
    if (n.lineLimit > 1) st.push(`display:-webkit-box;-webkit-line-clamp:${n.lineLimit};-webkit-box-orient:vertical;overflow:hidden`)
    return `<div style="${st.join(";")}">${esc(n.text)}</div>`
  }
  const st = ["display:flex", `flex-direction:${n.vertical ? "column" : "row"}`, "min-width:0", "box-sizing:border-box",
    n.vertical ? "align-items:flex-start" : `align-items:${n.align || "center"}`]
  if (n.backgroundColor) st.push(`background:${rgba(n.backgroundColor)}`)
  if (n.padding) st.push(`padding:${n.padding.map(x => x + "px").join(" ")}`)
  if (n.size) {
    if (n.size.width) st.push(`width:${n.size.width}px;flex:none`)
    if (n.size.height) st.push(`height:${n.size.height}px;flex:none`)
  }
  // Like SwiftUI: a stack is as wide as its content unless something inside expands sideways.
  const grows = expandsH(n) && !(n.size && n.size.width)
  if (parentVertical && grows) st.push("align-self:stretch")
  if (!parentVertical && grows) st.push("flex:1 1 0")
  if (parentVertical && expandsV(n) && !(n.size && n.size.height)) st.push("flex:1 1 0")
  return `<div style="${st.join(";")}">${n.children.map(c => node(c, n.vertical)).join("")}</div>`
}

function expandsH(n) {
  if (n.kind !== "stack" && n.kind !== "widget") return false
  return n.children.some(c => (c.kind === "spacer" && c.len == null && !n.vertical) || expandsH(c))
}

function expandsV(n) {
  if (n.kind !== "stack") return false
  return n.children.some(c => (c.kind === "spacer" && c.len == null && n.vertical) || expandsV(c))
}

export const SIZES = { small: [170, 170], medium: [364, 170], large: [364, 382], "small-se": [148, 148], "medium-se": [321, 148], "large-se": [321, 324], extraLargePortrait: [364, 594] }

export function render(widget, family) {
  const [w, h] = SIZES[family] || [364, 170]
  const bg = widget.backgroundColor ? rgba(widget.backgroundColor) : "#fff"
  const pad = widget.padding.map(x => x + "px").join(" ")
  return `<div style="width:${w}px;height:${h}px;border-radius:22px;overflow:hidden;background:${bg};display:flex;flex-direction:column;align-items:flex-start;padding:${pad};box-sizing:border-box;box-shadow:0 8px 24px rgba(0,0,0,.35)">` +
    widget.children.map(c => node(c, true)).join("") + `</div>`
}
