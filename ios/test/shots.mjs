// Renders the widget sizes with invented appointments to an HTML page for screenshots.
// Run: node ios/test/shots.mjs <out.html>
import fs from "node:fs"
import os from "node:os"
import path from "node:path"
import { makeEnv, run, render } from "./shim.mjs"

const e = (start, end, title, place, note = "") => ({ date: "2030-01-07", start, end, title, place, note })
const plan = [
  e("08:00", "08:30", "Frühsport", "Turnhalle", "Hr. Muster"),
  e("10:00", "11:30", "Gruppentherapie", "Raum 2", "Fr. Beispiel"),
  e("13:30", "14:15", "Aquafitness", "Schwimmbad", "Fr. Muster"),
  e("15:00", "15:45", "Entspannung", "Raum 5"),
  e("16:00", "16:30", "Einzelgespräch mit langer Bezeichnung", "Haus B, 2. OG", "Fr. Beispiel"),
  e("17:00", "17:30", "Vitalzeichen", "Station"),
  e("18:00", "18:45", "Abendrunde", "Raum 1"),
  e("19:00", "19:30", "Spaziergang", "Treffpunkt Eingang"),
]
const creds = { "tagesplan.user": "a", "tagesplan.pass": "b" }

async function shot(family, state, keychain = creds, now = "2030-01-07T10:15:00", se = false) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "tp-shot-"))
  fs.mkdirSync(path.join(dir, "tagesplan"))
  fs.writeFileSync(path.join(dir, "tagesplan", "state.json"), JSON.stringify(state))
  const env = makeEnv({ now, dir, family, keychain, screenHeight: se ? 667 : 932, fetchImpl: async () => { throw new Error("offline") } })
  await run(env)
  const size = se ? family + "-se" : family
  return `<figure><figcaption>${size} · ${now.slice(11)}</figcaption>${render(env.out.widget, size)}</figure>`
}

const at = new Date("2030-01-07T10:05:00").getTime()
const fresh = { plan, at, hidden: ["Vitalzeichen"] }
const parts = [
  await shot("small", fresh), await shot("medium", fresh), await shot("large", fresh),
  await shot("extraLargePortrait", fresh, creds, "2030-01-07T07:15:00"),
  await shot("medium", fresh, creds, "2030-01-07T18:10:00"),
  await shot("medium", { plan: [], at }),
  await shot("small", { plan: [] }, {}),
  await shot("small", fresh, creds, "2030-01-07T10:15:00", true), await shot("medium", fresh, creds, "2030-01-07T10:15:00", true),
  await shot("large", fresh, creds, "2030-01-07T10:15:00", true),
]
const fonts = path.resolve("app/src/main/res/font")
fs.writeFileSync(process.argv[2], `<!doctype html><meta charset=utf-8><style>
@font-face{font-family:R;font-weight:400;src:url(file://${fonts}/nunito_400.ttf)}
@font-face{font-family:R;font-weight:700;src:url(file://${fonts}/nunito_700.ttf)}
@font-face{font-family:R;font-weight:800;src:url(file://${fonts}/nunito_800.ttf)}
body{margin:0;padding:24px;background:#6b8fb5;font-family:R,sans-serif;display:flex;flex-wrap:wrap;gap:24px;align-items:flex-start}
figure{margin:0} figcaption{color:#fff;font:12px sans-serif;margin-bottom:6px}
</style>${parts.join("")}`)
