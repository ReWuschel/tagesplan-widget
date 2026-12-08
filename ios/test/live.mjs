// Live check against the real portal with ~/.config/planwidget.env (DBKG_EMAIL, DBKG_PASS).
// One login. Prints only counts and the shape, never appointment details or credentials.
// Run: node ios/test/live.mjs
import fs from "node:fs"
import os from "node:os"
import path from "node:path"
import { makeEnv, run, liveFetch } from "./shim.mjs"

const env = Object.fromEntries(fs.readFileSync(path.join(os.homedir(), ".config/planwidget.env"), "utf8")
  .split("\n").filter(l => l.includes("=")).map(l => [l.slice(0, l.indexOf("=")).trim(), l.slice(l.indexOf("=") + 1).trim()]))
const dir = fs.mkdtempSync(path.join(os.tmpdir(), "tagesplan-live-"))
// REDIRECTS=system tests the fallback mode (iOS follows redirects and keeps cookies itself).
if (process.env.REDIRECTS) {
  fs.mkdirSync(path.join(dir, "tagesplan"))
  fs.writeFileSync(path.join(dir, "tagesplan", "state.json"), JSON.stringify({ redirects: process.env.REDIRECTS }))
}
const e = makeEnv({ dir, fetchImpl: liveFetch(), keychain: { "tagesplan.user": env.DBKG_EMAIL, "tagesplan.pass": env.DBKG_PASS } })
await run(e)
const st = JSON.parse(fs.readFileSync(path.join(dir, "tagesplan", "state.json"), "utf8"))
console.log("requests:", e.requests.map(r => `${r.method} ${new URL(r.url).pathname}`).join(", "))
console.log("mode:", st.redirects, "| error:", st.error, "| entries:", st.plan.length, "| days:", [...new Set(st.plan.map(x => x.date))].join(","))
console.log("password kept:", "tagesplan.pass" in e.keychain, "| update seen:", JSON.stringify(st.update))
fs.rmSync(dir, { recursive: true })
