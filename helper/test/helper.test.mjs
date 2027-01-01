// End-to-end: spawns the built helper on 127.0.0.1 with a throwaway HOME and auto-approve (loopback only).
import { test, before, after } from "node:test"
import assert from "node:assert/strict"
import { spawn } from "node:child_process"
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, existsSync, chmodSync, realpathSync } from "node:fs"
import { tmpdir } from "node:os"
import { join } from "node:path"
import WebSocket from "ws"

const port = 40000 + Math.floor(Math.random() * 20000)
const base = `http://127.0.0.1:${port}`
const home = mkdtempSync(join(tmpdir(), "oc-helper-home-"))
const project = mkdtempSync(join(tmpdir(), "oc-helper-proj-"))
let helper
let helperLog = ""
const fakeAdb = join(home, "fake-adb")
const fakeBin = join(home, "fake-bin")
const fakeBd = join(fakeBin, "bd")

// Stand-in Beads CLI: fixtures for list/blocked, a call log for mutations, and a stale status guard.
const FAKE_BD = `#!/usr/bin/env node
const fs = require("fs")
const a = process.argv.slice(2)
const log = (extra) => fs.appendFileSync(process.env.OC_TEST_HOME + "/bd-calls.jsonl", JSON.stringify({ args: a, cwd: process.cwd(), ...extra }) + "\\n")
if (a[0] === "list") {
  console.log(JSON.stringify([
    { id: "bd-1", title: "Wire the board", status: "open", priority: 1, issue_type: "feature", assignee: "rizal", labels: ["app"], dependency_count: 0, comment_count: 2 },
    { id: "bd-2", title: "Blocked ticket", status: "open", priority: 2, issue_type: "task", dependency_count: 1 },
  ]))
} else if (a[0] === "blocked") {
  console.log(JSON.stringify([{ id: "bd-2", title: "Blocked ticket", blocked_by: ["bd-1"] }]))
} else if (a[0] === "show") {
  if (a[1] === "bd-missing") { console.error("Issue bd-missing not found"); process.exit(1) }
  console.log(JSON.stringify([{ id: a[1], title: "Wire the board", description: "hello", status: "open", priority: 1, issue_type: "feature", assignee: "rizal", owner: "me@example.com", acceptance_criteria: "works", design: "design", notes: "long notes", estimated_minutes: 90, due_at: "2027-01-03T07:39:07Z", external_ref: "gh-42", metadata: { team: "core" }, parent: "bd-0", labels: ["app"], dependencies: [{ id: "bd-9", title: "Dep", status: "closed", priority: 2, issue_type: "task", dependency_type: "blocks" }], created_by: "Doddy", started_at: "2027-01-01T00:00:00Z", lease_expires_at: "2027-01-01T01:00:00Z", heartbeat_at: "2027-01-01T00:30:00Z", comment_count: 1, revision: "123" }]))
} else if (a[0] === "comments") {
  console.log(JSON.stringify([{ id: "c1", issue_id: a[1], author: "rizal", text: "hello comment", created_at: "2027-01-01T00:00:00Z" }]))
} else if (a[0] === "update") {
  log({ kind: "update" })
  if (a[1] === "bd-stale") {
    console.error('Error updating bd-stale: status mismatch: bd-stale has status "closed", expected "open"')
    process.exit(13)
  }
  console.log(JSON.stringify([{ id: a[1], status: a[a.indexOf("--status") + 1] }]))
} else if (a[0] === "create") {
  log({ kind: "create" })
  console.log(JSON.stringify({ id: "bd-new", title: a[a.indexOf("--title") + 1], status: "open", priority: Number(a[a.indexOf("-p") + 1]), issue_type: a[a.indexOf("-t") + 1] }))
} else {
  console.error("unexpected bd args: " + a.join(" "))
  process.exit(2)
}
`

// Stand-in adb: canned `devices -l`, connect/pair/reverse answers, and a short logcat.
const FAKE_ADB = `#!/usr/bin/env node
const a = process.argv.slice(2)
const s = a[0] === "-s" ? a.splice(0, 2)[1] : null
const cmd = a[0]
if (cmd === "devices") {
  console.log("List of devices attached")
  console.log("emulator-5554          device product:sdk_gphone64 model:sdk_gphone64_arm64 device:emu64a transport_id:1")
  console.log("10DE5B08CN0006A        device usb:34603008X product:I2219T model:I2219 device:I2219 transport_id:2")
  console.log("100.64.1.2:5555        offline transport_id:3")
  if (require("fs").existsSync(process.env.OC_TEST_HOME + "/pixel9-started")) console.log("emulator-5556          device product:sdk model:Pixel_9 transport_id:4")
  if (require("fs").existsSync(process.env.OC_TEST_HOME + "/qr-connected")) console.log("192.168.0.42:41234     device product:PD2250 model:I2219 transport_id:5")
} else if (cmd === "connect") {
  // The QR test's connect service: adb didn't auto-connect, so the helper must.
  if (a[1] === "192.168.0.42:41234") require("fs").writeFileSync(process.env.OC_TEST_HOME + "/qr-connected", "")
  console.log(a[1] === "100.64.1.9:5555" ? "failed to connect to '100.64.1.9:5555': Connection refused" : "connected to " + a[1])
} else if (cmd === "mdns" && a[1] === "services") {
  const f = process.env.OC_TEST_HOME + "/mdns"
  console.log("List of discovered mdns services")
  if (require("fs").existsSync(f)) process.stdout.write(require("fs").readFileSync(f, "utf8"))
} else if (cmd === "pair") {
  // QR pairing (a 12-character password): the phone now also advertises its connect service.
  if (a[2] && a[2].length === 12) require("fs").appendFileSync(process.env.OC_TEST_HOME + "/mdns", "adb-XYZ\\t_adb-tls-connect._tcp\\t192.168.0.42:41234\\n")
  console.log("Successfully paired to " + a[1] + " [guid=adb-XYZ]")
}
else if (cmd === "reverse") console.log("8081")
else if (cmd === "emu" && a[1] === "avd") console.log(s === "emulator-5554" ? "Medium_Phone\\nOK" : s === "emulator-5556" ? "Pixel_9\\nOK" : "")
else if (cmd === "shell" && a[1] === "getprop") console.log("1")
else if (cmd === "logcat" && a.includes("-d")) {
  console.log("--------- beginning of main")
  console.log("11-18 16:00:00.000  1234  1250 I ReactNativeJS: Running \\"main\\" (from the backlog)")
} else if (cmd === "logcat") {
  const lines = [
    "11-18 17:01:02.100  1234  1250 I ReactNativeJS: Running \\"main\\"",
    "11-18 17:01:02.200  1234  1250 W ReactNativeJS: Possible unhandled promise",
    "11-18 17:01:02.300  1234  1251 E AndroidRuntime: FATAL EXCEPTION: main",
  ]
  for (const l of lines) console.log(l)
  setTimeout(() => {}, 60000)
} else { console.error("unknown " + a.join(" ")); process.exit(1) }
`

// Stand-in xcrun (simctl list/boot/shutdown/log) and simslim; a booted.json file holds the state.
const SIM_A = "0C0FFEE0-1111-4222-8333-944455556666"
const SIM_B = "AF3FBBFD-9BB6-4145-A832-88DB874CD364"
const FAKE_XCRUN = `#!/usr/bin/env node
const fs = require("fs"), f = process.env.OC_TEST_HOME + "/booted.json"
const booted = fs.existsSync(f) ? JSON.parse(fs.readFileSync(f, "utf8")) : ["${SIM_A}"]
const a = process.argv.slice(2)
if (a[0] !== "simctl") process.exit(1)
if (a[1] === "list") console.log(JSON.stringify({ devices: {
  "com.apple.CoreSimulator.SimRuntime.iOS-27-0": [
    { udid: "${SIM_A}", name: "iPhone 17", state: booted.includes("${SIM_A}") ? "Booted" : "Shutdown", isAvailable: true },
    { udid: "${SIM_B}", name: "iPad mini", state: booted.includes("${SIM_B}") ? "Booted" : "Shutdown", isAvailable: true }],
  "com.apple.CoreSimulator.SimRuntime.watchOS-12-0": [{ udid: "00000000-0000-0000-0000-000000000000", name: "Watch", state: "Shutdown", isAvailable: true }],
} }))
else if (a[1] === "spawn" && a[3] === "log" && a[4] === "show") console.log("Timestamp               Ty Process[PID:TID]\\n2026-11-19 05:40:00.000 Df MyApp[100:1a] [com.facebook.react.log:javascript] from the backlog")
else if (a[1] === "spawn" && a[3] === "log") {
  console.log("Filtering the log data using the predicate")
  console.log("2026-11-19 05:44:00.502 Df MyApp[100:1a] [com.facebook.react.log:javascript] hello from JS")
  console.log("2026-11-19 05:44:00.600 E  MyApp[100:1b] [com.apple.network:path] boom")
  setTimeout(() => {}, 60000)
} else process.exit(2)
`
const FAKE_SIMSLIM = `#!/usr/bin/env node
const fs = require("fs"), f = process.env.OC_TEST_HOME + "/booted.json"
const booted = fs.existsSync(f) ? JSON.parse(fs.readFileSync(f, "utf8")) : ["${SIM_A}"]
const [cmd, udid] = process.argv.slice(2)
fs.appendFileSync(process.env.OC_TEST_HOME + "/simslim.log", process.argv.slice(2).join(" ") + "\\n")
if (cmd === "list") console.log(JSON.stringify(booted.map((u) => ({ udid: u, state: "Booted", managedDisabled: u === "${SIM_A}" ? 173 : 0, managedTotal: 173, memory: { bytes: 900000000 } }))))
else if (cmd === "on" || cmd === "off" || cmd === "boot") { console.log("Done. " + cmd); fs.writeFileSync(f, JSON.stringify([...new Set([...booted, udid])])) }
else if (cmd === "shutdown") fs.writeFileSync(f, JSON.stringify(booted.filter((u) => u !== udid)))
`
const fakeXcrun = join(home, "fake-xcrun")
const fakeSimslim = join(home, "fake-simslim")
const fakeCompanion = join(home, "fake-idb-companion")
const fakeEmulator = join(home, "fake-emulator")
const fakeAvdslim = join(home, "fake-avdslim")

before(async () => {
  mkdirSync(fakeBin, { recursive: true })
  writeFileSync(fakeBd, FAKE_BD)
  chmodSync(fakeBd, 0o755)
  writeFileSync(fakeAdb, FAKE_ADB)
  chmodSync(fakeAdb, 0o755)
  writeFileSync(fakeEmulator, "#!/bin/sh\n[ \"$1\" = -list-avds ] && printf 'Medium_Phone\\nPixel_9\\n'\n")
  chmodSync(fakeEmulator, 0o755)
  writeFileSync(fakeAvdslim, "#!/bin/sh\necho \"avdslim $*\"\ntouch \"$OC_TEST_HOME/pixel9-started\"\n")
  chmodSync(fakeAvdslim, 0o755)
  writeFileSync(fakeCompanion, "#!/bin/sh\necho 'idb_companion: simulator not booted' >&2\nexit 3\n")
  chmodSync(fakeCompanion, 0o755)
  writeFileSync(fakeXcrun, FAKE_XCRUN)
  chmodSync(fakeXcrun, 0o755)
  writeFileSync(fakeSimslim, FAKE_SIMSLIM)
  chmodSync(fakeSimslim, 0o755)
  mkdirSync(join(project, "src"), { recursive: true })
  writeFileSync(join(project, "tsconfig.json"), JSON.stringify({ compilerOptions: { strict: true, jsx: "react-jsx", target: "es2022", module: "esnext", moduleResolution: "bundler" } }))
  writeFileSync(join(project, "src", "a.ts"), "export const greeting = 'hi'\nexport function shout(s: string) { return s.toUpperCase() }\n")
  writeFileSync(join(project, "src", "b.ts"), "import { shout } from './a'\nconst n: number = 'oops'\nshout('x').toLower\n")
  helper = spawn(process.execPath, ["dist/helper.mjs", "--port", String(port), "--host", "127.0.0.1"], {
    env: { ...process.env, HOME: home, PATH: `${fakeBin}:${process.env.PATH ?? ""}`, OC_HELPER_AUTO_APPROVE: "1", OC_HELPER_ADB: fakeAdb, OC_HELPER_EMULATOR: fakeEmulator, OC_HELPER_AVDSLIM: fakeAvdslim, OC_HELPER_XCRUN: fakeXcrun, OC_HELPER_SIMSLIM: fakeSimslim, OC_HELPER_IDB_COMPANION: fakeCompanion, OC_HELPER_DNSSD: join(home, "no-dns-sd"), OC_TEST_HOME: home },
    stdio: ["ignore", "pipe", "pipe"],
  })
  await new Promise((resolve, reject) => {
    helper.stdout.on("data", (d) => { helperLog += String(d); if (String(d).includes("listening")) resolve() })
    helper.stderr.on("data", (d) => { helperLog += String(d) })
    helper.on("exit", (c) => reject(new Error(`helper exited ${c}`)))
  })
})

after(() => helper?.kill())

const post = (path, body) => fetch(base + path, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body) })

let token
test("info + pairing", async () => {
  const info = await (await fetch(base + "/helper/info")).json()
  assert.equal(info.name, "opencode-mobile-helper")
  assert.ok(info.features.includes("lsp"))
  assert.ok(info.features.includes("metro"))
  assert.ok(info.features.includes("adb"), "adb advertised when platform-tools are found")
  const start = await (await post("/helper/pair/start", { device: "Test phone" })).json()
  assert.match(start.code, /^\d{4}$/)
  const res = await post("/helper/pair/wait", { requestId: start.requestId })
  assert.equal(res.status, 200)
  token = (await res.json()).token
  assert.ok(token.length > 30)
  const devices = JSON.parse(readFileSync(join(home, ".config", "opencode-mobile-helper", "devices.json"), "utf8"))
  assert.equal(devices.length, 1)
  assert.ok(!JSON.stringify(devices).includes(token), "token stored only as a hash")
  await new Promise((r) => setTimeout(r, 100))
  assert.ok(!helperLog.includes(token), "the helper never prints the bearer token")
  assert.ok(!helperLog.includes(`code ${start.code}`), "the helper never prints the pairing code")
})

function connect(auth) {
  return new Promise((resolve, reject) => {
    const ws = new WebSocket(`ws://127.0.0.1:${port}/helper/ws`, { headers: auth ? { authorization: `Bearer ${auth}` } : {} })
    ws.on("open", () => resolve(ws))
    ws.on("unexpected-response", (_req, res) => reject(new Error(`HTTP ${res.statusCode}`)))
    ws.on("error", reject)
  })
}

test("websocket refuses missing or wrong tokens", async () => {
  await assert.rejects(connect(null), /401/)
  await assert.rejects(connect("x".repeat(43)), /401/)
})

test("lsp: completions + diagnostics through the relay, and format", async () => {
  const ws = await connect(token)
  let nextId = 1
  const waiting = new Map()
  const lspWaiting = new Map()
  const diagnostics = []
  let session
  ws.on("message", (raw) => {
    const msg = JSON.parse(String(raw))
    if (msg.id != null && waiting.has(msg.id)) { waiting.get(msg.id)(msg); waiting.delete(msg.id); return }
    if (msg.method === "lsp.message") {
      const lsp = JSON.parse(msg.params.message)
      if (lsp.id != null && lspWaiting.has(lsp.id)) { lspWaiting.get(lsp.id)(lsp); lspWaiting.delete(lsp.id) }
      else if (lsp.method === "textDocument/publishDiagnostics") diagnostics.push(lsp.params)
      else if (lsp.id != null && lsp.method) ws.send(JSON.stringify({ method: "lsp.send", params: { session, message: JSON.stringify({ jsonrpc: "2.0", id: lsp.id, result: null }) } }))
    }
  })
  const rpc = (method, params) => new Promise((resolve) => { const id = nextId++; waiting.set(id, resolve); ws.send(JSON.stringify({ id, method, params })) })
  let lspId = 1
  const lsp = (method, params) => new Promise((resolve) => {
    const id = lspId++
    lspWaiting.set(id, resolve)
    ws.send(JSON.stringify({ method: "lsp.send", params: { session, message: JSON.stringify({ jsonrpc: "2.0", id, method, params }) } }))
  })
  const notifyLsp = (method, params) => ws.send(JSON.stringify({ method: "lsp.send", params: { session, message: JSON.stringify({ jsonrpc: "2.0", method, params }) } }))

  assert.match((await rpc("lsp.start", { root: "/" })).error.message, /absolute folder/)
  session = (await rpc("lsp.start", { root: project })).result.session
  const init = await lsp("initialize", { processId: null, rootUri: `file://${project}`, capabilities: { textDocument: { publishDiagnostics: {} } } })
  assert.ok(init.result.capabilities.completionProvider, "server advertises completions")
  notifyLsp("initialized", {})
  const uri = `file://${project}/src/b.ts`
  notifyLsp("textDocument/didOpen", { textDocument: { uri, languageId: "typescript", version: 1, text: readFileSync(join(project, "src", "b.ts"), "utf8") } })
  let items = []
  for (let i = 0; i < 20 && !items.some((x) => x.label === "toLowerCase"); i++) {
    const completion = await lsp("textDocument/completion", { textDocument: { uri }, position: { line: 2, character: 18 } })
    items = completion.result?.items ?? completion.result ?? []
    if (!items.length) await new Promise((r) => setTimeout(r, 300))
  }
  assert.ok(items.some((i) => i.label === "toLowerCase"), `string methods offered: ${items.slice(0, 5).map((i) => i.label)}`)
  for (let i = 0; i < 50 && !diagnostics.some((d) => d.uri === uri && d.diagnostics.length); i++) await new Promise((r) => setTimeout(r, 200))
  const messages = diagnostics.filter((d) => d.uri === uri).flatMap((d) => d.diagnostics.map((x) => x.message))
  assert.ok(messages.some((m) => /not assignable to type 'number'/.test(m)), `type error reported: ${messages}`)
  const def = await lsp("textDocument/definition", { textDocument: { uri }, position: { line: 0, character: 10 } })
  const target = Array.isArray(def.result) ? def.result[0] : def.result
  assert.match(target.uri ?? target.targetUri, /src\/a\.ts$/)

  const formatted = (await rpc("format", { root: project, path: "src/x.ts", text: "const  a = {b:1}" })).result
  assert.equal(formatted.text, "const a = { b: 1 };\n")
  assert.deepEqual(formatted.steps, ["prettier"])
  assert.match((await rpc("format", { root: project, path: "../evil.ts", text: "x" })).error.message, /outside/)

  // Reconnect: after a stop, a fresh session (what the editor does when the page reloads) works.
  assert.ok((await rpc("lsp.stop", { session })).result.ok)
  session = (await rpc("lsp.start", { root: project })).result.session
  const again = await lsp("initialize", { processId: null, rootUri: `file://${project}`, capabilities: {} })
  assert.ok(again.result.capabilities.completionProvider, "a second relay session initializes")
  assert.ok((await rpc("lsp.stop", { session })).result.ok)
  ws.close()
})

test("beads: list, status update with guard, create", async () => {
  const ws = await connect(token)
  let nextId = 1
  const waiting = new Map()
  ws.on("message", (raw) => {
    const msg = JSON.parse(String(raw))
    if (msg.id != null && waiting.has(msg.id)) { waiting.get(msg.id)(msg); waiting.delete(msg.id) }
  })
  const rpc = (method, params) => new Promise((resolve) => { const id = nextId++; waiting.set(id, resolve); ws.send(JSON.stringify({ id, method, params })) })

  const repo = mkdtempSync(join(tmpdir(), "oc-helper-beads-"))
  mkdirSync(join(repo, ".beads"))
  const noBeads = mkdtempSync(join(tmpdir(), "oc-helper-nobeads-"))

  const info = await (await fetch(base + "/helper/info")).json()
  assert.ok(info.features.includes("beads"), "beads advertised")
  assert.match((await rpc("beads.list", { root: noBeads })).error.message, /No \.beads folder/)
  assert.match((await rpc("beads.list", { root: "/" })).error.message, /absolute folder/)

  const list = (await rpc("beads.list", { root: repo })).result
  assert.equal(list.issues.length, 2)
  assert.equal(list.issues[0].title, "Wire the board")
  assert.deepEqual(list.blockedBy, { "bd-2": ["bd-1"] })
  assert.ok(list.fetchedAt > 0)

  const shown = (await rpc("beads.show", { root: repo, id: "bd-1" })).result
  assert.equal(shown.issue.id, "bd-1")
  assert.equal(shown.issue.acceptance_criteria, "works")
  assert.equal(shown.issue.notes, "long notes")
  assert.equal(shown.comments.length, 1)
  assert.equal(shown.comments[0].text, "hello comment")
  assert.match((await rpc("beads.show", { root: repo, id: "bd-missing" })).error.message, /not found/)
  assert.match((await rpc("beads.show", { root: repo, id: "a b" })).error.message, /Invalid ticket id/)

  assert.deepEqual((await rpc("beads.setStatus", { root: repo, id: "bd-1", status: "in_progress", from: "open" })).result, { ok: true })
  assert.match((await rpc("beads.setStatus", { root: repo, id: "bd-1", status: "nope" })).error.message, /status/)
  assert.match((await rpc("beads.setStatus", { root: repo, id: "bd-1; rm -rf /", status: "open" })).error.message, /Invalid ticket id/)
  assert.match((await rpc("beads.setStatus", { root: repo, id: "bd-stale", status: "in_progress", from: "open" })).error.message, /status mismatch/)

  const created = (await rpc("beads.create", { root: repo, title: "Ship it", priority: 1, type: "bug", description: "details" })).result
  assert.equal(created.id, "bd-new")
  assert.match((await rpc("beads.create", { root: repo, title: "  " })).error.message, /Title/)
  assert.match((await rpc("beads.create", { root: repo, title: "x", priority: 9 })).error.message, /Priority/)
  assert.match((await rpc("beads.create", { root: repo, title: "x", type: "weird" })).error.message, /type/)

  const calls = readFileSync(join(home, "bd-calls.jsonl"), "utf8").trim().split("\n").map((l) => JSON.parse(l))
  const update = calls.find((c) => c.kind === "update" && c.args[1] === "bd-1")
  assert.deepEqual(update.args, ["update", "bd-1", "--status", "in_progress", "--json", "--if-status", "open"])
  assert.equal(update.cwd, realpathSync(repo), "bd runs inside the project folder")
  const create = calls.find((c) => c.kind === "create" && c.args.includes("Ship it"))
  assert.deepEqual(create.args, ["create", "--json", "--title", "Ship it", "-p", "1", "-t", "bug", "-d", "details"])
  ws.close()
})

test("pair.revoke: a phone unpairs itself and its token stops working", async () => {
  const start = await (await post("/helper/pair/start", { device: "Second phone" })).json()
  const res = await post("/helper/pair/wait", { requestId: start.requestId })
  assert.equal(res.status, 200)
  const own = (await res.json()).token

  const ws = await connect(own)
  const revoked = await new Promise((resolve) => {
    ws.on("message", (raw) => { const m = JSON.parse(String(raw)); if (m.id === 1) resolve(m) })
    ws.send(JSON.stringify({ id: 1, method: "pair.revoke", params: {} }))
  })
  assert.equal(revoked.result.removed, true)
  ws.close()

  const devices = JSON.parse(readFileSync(join(home, ".config", "opencode-mobile-helper", "devices.json"), "utf8"))
  assert.equal(devices.length, 1, "only the first phone is still paired")
  await assert.rejects(connect(own), /401/, "the revoked token can't reconnect")

  // Re-pair: the same phone pairs again and gets a fresh token (what "Pair" does after Unpair).
  const again = await (await post("/helper/pair/start", { device: "Second phone" })).json()
  const againRes = await post("/helper/pair/wait", { requestId: again.requestId })
  assert.equal(againRes.status, 200)
  const fresh = (await againRes.json()).token
  assert.notEqual(fresh, own)
  const reconnected = await connect(fresh)
  reconnected.close()
})

// A stand-in for `react-native start`: answers /status and /reload like Metro, repaints a progress
// line with \r, and reports a resolve error on stderr.
const FAKE_METRO = `#!/usr/bin/env node
const http = require("http")
const { WebSocketServer } = require(${JSON.stringify(join(process.cwd(), "node_modules", "ws"))})
const port = Number(process.argv[process.argv.indexOf("--port") + 1])
const server = http.createServer((req, res) => {
  if (req.url === "/status") return res.end("packager-status:running")
  res.statusCode = 404; res.end()
})
// Metro's message socket: the reload broadcast arrives here.
const wss = new WebSocketServer({ server, path: "/message" })
wss.on("connection", (ws) => ws.on("message", (m) => { if (JSON.parse(String(m)).method === "reload") console.log("reload received") }))
server.listen(port, "127.0.0.1", () => {
  console.log("\\u001b[1mWelcome to Metro\\u001b[22m on " + port + " in " + process.cwd())
  process.stdout.write("BUNDLE  ./index.js 10.0%\\rBUNDLE  ./index.js 55.0%\\rBUNDLE  ./index.js 100.0%\\n")
  console.error("error: Unable to resolve module ./Missing from App.tsx")
})
process.on("SIGTERM", () => { console.log("bye"); process.exit(0) })
`

test("metro: detect, start, logs, reload, stop", async () => {
  const rn = mkdtempSync(join(tmpdir(), "oc-helper-rn-"))
  writeFileSync(join(rn, "package.json"), JSON.stringify({ name: "app", scripts: { start: "react-native start" }, dependencies: { "react-native": "0.76.0", react: "18.3.1" } }))
  mkdirSync(join(rn, "node_modules", ".bin"), { recursive: true })
  writeFileSync(join(rn, "node_modules", ".bin", "react-native"), FAKE_METRO)
  chmodSync(join(rn, "node_modules", ".bin", "react-native"), 0o755)
  const expo = mkdtempSync(join(tmpdir(), "oc-helper-expo-"))
  writeFileSync(join(expo, "package.json"), JSON.stringify({ dependencies: { expo: "~52.0.0", "react-native": "0.76.0" } }))

  const ws = await connect(token)
  let nextId = 1
  const waiting = new Map()
  const logs = []
  const states = []
  ws.on("message", (raw) => {
    const msg = JSON.parse(String(raw))
    if (msg.id != null && waiting.has(msg.id)) { waiting.get(msg.id)(msg); waiting.delete(msg.id) }
    else if (msg.method === "metro.log" && msg.params.root === rn) {
      if (msg.params.replace && logs.length && logs[logs.length - 1].seq === msg.params.line.seq) logs[logs.length - 1] = msg.params.line
      else logs.push(msg.params.line)
    } else if (msg.method === "metro.status" && msg.params.root === rn) states.push(msg.params.state)
  })
  const rpc = (method, params) => new Promise((resolve) => { const id = nextId++; waiting.set(id, resolve); ws.send(JSON.stringify({ id, method, params })) })
  const until = async (pred, what) => { for (let i = 0; i < 80 && !pred(); i++) await new Promise((r) => setTimeout(r, 100)); assert.ok(pred(), what) }

  assert.equal((await rpc("metro.status", { root: expo })).result.detected, "npx expo start --port 8081")
  assert.match((await rpc("metro.status", { root: project })).result.detectError, /No package.json/)
  const web = mkdtempSync(join(tmpdir(), "oc-helper-web-"))
  writeFileSync(join(web, "package.json"), JSON.stringify({ dependencies: { react: "18.3.1" } }))
  assert.match((await rpc("metro.start", { root: web })).error.message, /Not a React Native/)
  assert.match((await rpc("metro.start", { root: rn, port: 80 })).error.message, /port/)

  const metroPort = 30000 + Math.floor(Math.random() * 9000)
  const started = (await rpc("metro.start", { root: rn, port: metroPort })).result
  assert.equal(started.state, "starting")
  assert.equal(started.command, `npx react-native start --port ${metroPort}`)
  await until(() => states.includes("running"), `state reaches running: ${states}`)
  await until(() => logs.some((l) => l.level === "error"), "error line arrives")
  const texts = logs.map((l) => l.text)
  assert.ok(texts.some((t) => t === `Welcome to Metro on ${metroPort} in ${rn}` || t.startsWith("Welcome to Metro")), `ANSI stripped: ${texts}`)
  assert.equal(texts.filter((t) => t.startsWith("BUNDLE")).length, 1, `progress collapsed into one line: ${texts}`)
  assert.ok(texts.includes("BUNDLE  ./index.js 100.0%"))
  assert.match(logs.find((l) => l.level === "error").text, /Unable to resolve module/)

  // A second phone (or this one after a 4G drop) catches up from the buffer.
  const status = (await rpc("metro.status", { root: rn })).result
  assert.equal(status.state, "running")
  assert.equal(status.errors, 1)
  assert.ok(status.lines.some((l) => /Unable to resolve/.test(l.text)))

  assert.equal((await rpc("metro.reload", { root: rn })).result.via, "message")
  await until(() => logs.some((l) => l.text === "reload received"), "app reload reached Metro")

  const stopped = (await rpc("metro.stop", { root: rn })).result
  assert.equal(stopped.state, "stopped")
  await until(() => logs.some((l) => l.text === "bye"), "Metro got SIGTERM")
  assert.match((await rpc("metro.reload", { root: rn })).error.message, /isn't running/)
  ws.close()
})

test("adb: devices, connect, pair, build & run, logcat", async () => {
  const ws = await connect(token)
  let nextId = 1
  const waiting = new Map()
  const runLogs = []
  const runStates = []
  const logcat = []
  const app = mkdtempSync(join(tmpdir(), "oc-helper-gradle-"))
  writeFileSync(join(app, "gradlew"), "#!/bin/sh\necho \"> Task :app:installDebug\"\necho \"Installing APK on $ANDROID_SERIAL\" \necho \"w: some kotlin warning\" 1>&2\necho BUILD SUCCESSFUL\n")
  chmodSync(join(app, "gradlew"), 0o755)
  ws.on("message", (raw) => {
    const m = JSON.parse(String(raw))
    if (m.id != null && waiting.has(m.id)) { waiting.get(m.id)(m); waiting.delete(m.id) }
    else if (m.method === "run.log" && m.params.root === app) runLogs.push(m.params.line)
    else if (m.method === "run.status" && m.params.root === app) runStates.push(m.params.state)
    else if (m.method === "logcat.lines") logcat.push(...m.params.lines)
  })
  const rpc = (method, params) => new Promise((resolve) => { const id = nextId++; waiting.set(id, resolve); ws.send(JSON.stringify({ id, method, params })) })
  const until = async (pred, what) => { for (let i = 0; i < 60 && !pred(); i++) await new Promise((r) => setTimeout(r, 100)); assert.ok(pred(), what) }

  const { devices } = (await rpc("adb.devices", {})).result
  assert.deepEqual(devices.map((d) => [d.serial, d.transport, d.state]), [
    ["emulator-5554", "emulator", "device"], ["10DE5B08CN0006A", "usb", "device"], ["100.64.1.2:5555", "wifi", "offline"],
  ])
  assert.equal(devices[1].model, "I2219")
  assert.match((await rpc("adb.connect", { host: "100.64.1.2", port: 5555 })).result.output, /connected to/)
  assert.match((await rpc("adb.connect", { host: "100.64.1.9", port: 5555 })).error.message, /refused/)
  assert.match((await rpc("adb.connect", { host: "a;rm -rf /", port: 5555 })).error.message, /host/)
  assert.match((await rpc("adb.pair", { host: "100.64.1.2", port: 37001, code: "123" })).error.message, /6 digits/)
  assert.match((await rpc("adb.pair", { host: "100.64.1.2", port: 37001, code: "123456" })).result.output, /Successfully paired/)

  assert.equal((await rpc("run.status", { root: app })).result.detected, "./gradlew installDebug")
  assert.match((await rpc("run.status", { root: project })).result.detectError, /Nothing to build/)
  const started = (await rpc("run.start", { root: app, serial: "emulator-5554" })).result
  assert.equal(started.state, "running")
  await until(() => runStates.includes("succeeded"), `build finishes: ${runStates}`)
  const texts = runLogs.map((l) => l.text)
  assert.ok(texts.includes("Installing APK on emulator-5554"), `ANDROID_SERIAL passed: ${texts}`)
  assert.equal(runLogs.find((l) => l.text.startsWith("w:")).level, "warn")
  assert.equal(runLogs.filter((l) => l.level === "error").length, 0, "a successful build has no red lines")
  assert.match((await rpc("run.start", { root: app, serial: "bad serial!" })).error.message, /device/)

  const { id } = (await rpc("logcat.start", { serial: "emulator-5554", mode: "app" })).result
  await until(() => logcat.length >= 4, "backlog + live lines arrive")
  assert.ok(logcat[0].text.includes("from the backlog"), "filtered backlog comes first")
  assert.deepEqual(logcat.slice(1).map((l) => l.level), ["info", "warn", "error"])
  assert.match((await rpc("logcat.start", { serial: "emulator-5554", mode: "nope" })).error.message, /mode/)
  assert.ok((await rpc("logcat.stop", { id })).result.ok)
  ws.close()
})

test("emulators: list AVDs with running serials, start through avdslim", async () => {
  const ws = await connect(token)
  let nextId = 1
  const waiting = new Map()
  const logs = []
  const states = []
  ws.on("message", (raw) => {
    const m = JSON.parse(String(raw))
    if (m.id != null && waiting.has(m.id)) { waiting.get(m.id)(m); waiting.delete(m.id) }
    else if (m.method === "emu.log") logs.push(m.params.text)
    else if (m.method === "emu.status") states.push(m.params.state)
  })
  const rpc = (method, params) => new Promise((resolve) => { const id = nextId++; waiting.set(id, resolve); ws.send(JSON.stringify({ id, method, params })) })
  const until = async (pred, what) => { for (let i = 0; i < 50 && !pred(); i++) await new Promise((r) => setTimeout(r, 100)); assert.ok(pred(), what) }

  const info = await (await fetch(base + "/helper/info")).json()
  assert.ok(info.features.includes("emulator"))
  const list = (await rpc("emu.list", {})).result
  assert.equal(list.avdslim, true)
  assert.deepEqual(list.avds, [{ name: "Medium_Phone", serial: "emulator-5554" }, { name: "Pixel_9", serial: null }])
  assert.match((await rpc("emu.start", { avd: "Medium_Phone" })).error.message, /already running/)
  assert.match((await rpc("emu.start", { avd: "Nope; rm -rf" })).error.message, /No AVD/)
  assert.equal((await rpc("emu.start", { avd: "Pixel_9", headless: true, ram: 2048 })).result.via, "avdslim")
  await until(() => states.includes("booted"), `boots: ${states}`)
  assert.ok(logs.includes("avdslim start Pixel_9 --ram=2048 --headless"), `AVD named explicitly: ${logs}`)
  assert.match((await rpc("emu.stop", { serial: "10DE5B08CN0006A" })).error.message, /Only emulators/)
  ws.close()
})

test("ios simulators: list, start slim / stock through simslim, stop, log, build & run", async () => {
  const ws = await connect(token)
  let nextId = 1
  const waiting = new Map()
  const states = []
  const logcat = []
  ws.on("message", (raw) => {
    const m = JSON.parse(String(raw))
    if (m.id != null && waiting.has(m.id)) { waiting.get(m.id)(m); waiting.delete(m.id) }
    else if (m.method === "sim.status") states.push(`${m.params.name}:${m.params.state}`)
    else if (m.method === "logcat.lines") logcat.push(...m.params.lines)
  })
  const rpc = (method, params) => new Promise((resolve) => { const id = nextId++; waiting.set(id, resolve); ws.send(JSON.stringify({ id, method, params })) })
  const until = async (pred, what) => { for (let i = 0; i < 50 && !pred(); i++) await new Promise((r) => setTimeout(r, 100)); assert.ok(pred(), what) }

  assert.ok((await (await fetch(base + "/helper/info")).json()).features.includes("ios"))
  const list = (await rpc("sim.list", {})).result
  assert.equal(list.simslim, true)
  assert.deepEqual(list.sims.map((s) => [s.name, s.runtime, s.booted, s.slim]), [["iPhone 17", "iOS 27.0", true, true], ["iPad mini", "iOS 27.0", false, null]], "iOS only, booted first, slim from simslim")
  assert.match((await rpc("sim.start", { udid: SIM_A })).error.message, /already running/)
  assert.match((await rpc("sim.start", { udid: "nope; rm -rf /" })).error.message, /simulator/)

  assert.equal((await rpc("sim.start", { udid: SIM_B, slim: false })).result.via, "simslim")
  await until(() => states.includes("iPad mini:booted"), `boots: ${states}`)
  assert.ok(readFileSync(join(home, "simslim.log"), "utf8").includes(`off ${SIM_B}\nboot ${SIM_B}`), "stock start: simslim off, then boot")
  assert.ok((await rpc("sim.stop", { udid: SIM_B })).result.ok)
  assert.equal((await rpc("sim.start", { udid: SIM_B })).result.state, "starting")
  await until(() => states.filter((s) => s === "iPad mini:booted").length === 2, `boots slim: ${states}`)
  assert.ok(readFileSync(join(home, "simslim.log"), "utf8").includes(`on ${SIM_B}`), "slim start: simslim on")
  await rpc("sim.stop", { udid: SIM_B })

  // The Logs tab: same logcat.* calls, a UDID as the serial.
  const { id } = (await rpc("logcat.start", { serial: SIM_A, mode: "app" })).result
  await until(() => logcat.length >= 3, `backlog + live: ${JSON.stringify(logcat)}`)
  assert.deepEqual(logcat.map((l) => [l.level, l.text]), [
    ["info", "05:40:00 I MyApp: from the backlog"],
    ["info", "05:44:00 I MyApp: hello from JS"],
    ["error", "05:44:00 E MyApp: [com.apple.network:path] boom"],
  ])
  await rpc("logcat.stop", { id })
  // The live screen goes through idb's companion; this stand-in fails the way a missing simulator does.
  assert.ok((await (await fetch(base + "/helper/info")).json()).features.includes("simscreen"))
  assert.match((await rpc("screen.start", { serial: SIM_A })).error.message, /idb_companion exited \(3\): idb_companion: simulator not booted/)

  // Build & run: a simulator UDID picks run:ios (no adb reverse).
  const app = mkdtempSync(join(tmpdir(), "oc-helper-ios-"))
  writeFileSync(join(app, "package.json"), JSON.stringify({ dependencies: { expo: "54.0.0" } }))
  const st = (await rpc("run.status", { root: app })).result
  assert.equal(st.detectedIos, "npx expo run:ios --device <device> --no-bundler")
  assert.equal(st.detected, "npx expo run:android --device <device> --no-bundler")
  const bare = mkdtempSync(join(tmpdir(), "oc-helper-gradle-"))
  writeFileSync(join(bare, "gradlew"), "#!/bin/sh\n")
  assert.match((await rpc("run.status", { root: bare })).result.detectIosError, /Expo or React Native/)
  ws.close()
})

test("adb: QR pairing finds the scanned phone, pairs, connects; cancel", async () => {
  const ws = await connect(token)
  let nextId = 1
  const waiting = new Map()
  const qr = []
  ws.on("message", (raw) => {
    const m = JSON.parse(String(raw))
    if (m.id != null && waiting.has(m.id)) { waiting.get(m.id)(m); waiting.delete(m.id) }
    else if (m.method === "adb.qr") qr.push(m.params)
  })
  const rpc = (method, params) => new Promise((resolve) => { const id = nextId++; waiting.set(id, resolve); ws.send(JSON.stringify({ id, method, params })) })
  const until = async (pred, what) => { for (let i = 0; i < 150 && !pred(); i++) await new Promise((r) => setTimeout(r, 100)); assert.ok(pred(), what) }

  const info = await (await fetch(base + "/helper/info")).json()
  assert.ok(info.features.includes("adbqr"))
  const start = (await rpc("adb.qrStart", {})).result
  assert.match(start.name, /^opencode-[a-z2-9]{8}$/)
  assert.match(start.password, /^[a-z2-9]{12}$/)
  assert.equal(start.payload, `WIFI:T:ADB;S:${start.name};P:${start.password};;`)
  assert.equal(start.state, "waiting")
  await new Promise((r) => setTimeout(r, 300))
  // The target phone scanned the code: it advertises the pairing service under our name.
  writeFileSync(join(home, "mdns"), `${start.name}\t_adb-tls-pairing._tcp\t192.168.0.42:37099\n`)
  await until(() => qr.some((p) => p.id === start.id && ["connected", "failed"].includes(p.state)), `QR pairing ends: ${JSON.stringify(qr)}`)
  const mine = qr.filter((p) => p.id === start.id)
  assert.deepEqual(mine.map((p) => p.state), ["pairing", "connecting", "connected"], JSON.stringify(mine))
  assert.equal(mine[0].address, "192.168.0.42:37099")
  assert.equal(mine.at(-1).serial, "192.168.0.42:41234")

  const second = (await rpc("adb.qrStart", {})).result
  assert.notEqual(second.name, start.name)
  assert.ok((await rpc("adb.qrCancel", { id: second.id })).result.ok)
  await until(() => qr.some((p) => p.id === second.id), "cancel is reported")
  assert.equal(qr.find((p) => p.id === second.id).state, "cancelled")
  ws.close()
})
