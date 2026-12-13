// stdio MCP server: an agent drives the Mac's Android emulators / adb devices and iOS simulators
// through the same helper that the phone app uses.
//
//   node dist/mcp.mjs        (stdio JSON-RPC; stdout is the protocol, diagnostics go to stderr)
//
// Everything is bounded: command timeouts, output caps, tree/logcat line caps, image width. Tools that
// need a real device fail with a message naming the tool, the serial and the command.
import { existsSync, readdirSync, statSync } from "node:fs"
import { basename, isAbsolute, join } from "node:path"
import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js"
import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js"
import { z } from "zod"
import { checkSerial, listDevices } from "./adb.ts"
import { listAvds } from "./emu.ts"
import { isSimulator, listSims } from "./sim.ts"
import { VERSION, checkRoot, emulators, runs, simulators } from "./server.ts"
import { adbShell, adbText, dumpUiXml, safeSerial, screenshotPng, simctl, waitForBoot } from "./mcp/deviceExec.ts"
import { parseDisplaySize, pinchPlan, scrcpyTouchMessage } from "./mcp/gestures.ts"
import { ScrcpyControlSession } from "./screen.ts"
import {
  type AmStartResult, type Rotation,
  amStartPlan, checkAppId, clamp, crashesFrom, darkModeArgs, effectiveWindow, filterLogcat, fontScaleArgs, fontScaleValue,
  keyCommand, logcatArgs, parseAmStart, parseComponent, parseFocus, parseLogLevel, parseNightMode, parseWmDensity, parseWmSize,
  resolveActivityArgs, rotateCommands, rotationLabel, swipeArgs, swipePoints, typeTextCommand, windowArgs, windowPlan, WINDOW_RESET_ARGS, type Direction,
} from "./mcp/commands.ts"
import {
  type UiNode,
  centerOf, chooseNode, dedupeMatches, describeNode, dumpTree, findMatches, isVisible, parseSelector, parseUiDump,
  selectorLabel,
} from "./mcp/selector.ts"
import {
  appIdOrDefault, enrichTargets, evaluateExpression, noWebViewError, openWebViewSession, pageTargets, pickTarget, targetLines,
} from "./mcp/cdp.ts"

type Text = { type: "text"; text: string }
type Image = { type: "image"; data: string; mimeType: string }
interface ToolResult { [key: string]: unknown; content: (Text | Image)[]; isError?: boolean }

const t = (text: string): Text => ({ type: "text", text })
const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms))
const image = (png: Buffer): Image => ({ type: "image", data: png.toString("base64"), mimeType: "image/png" })

const NOT_IOS = (tool: string, what = "this") => new Error(`${tool}: not supported on iOS simulator — simctl has no ${what} API`)

const selection = z.union([
  z.string(),
  z.object({
    text: z.string().optional(),
    id: z.string().optional(),
    desc: z.string().optional(),
    point: z.object({ x: z.number(), y: z.number() }).optional(),
  }),
]).describe("Bare string = text substring; or { text, id (resource-id suffix), desc, point }")

const pointArg = z.union([z.object({ x: z.number(), y: z.number() }), z.string()]).describe("Screen point {x,y} in px, or a selector")

/** Adds the tool name to errors that don't already carry one; the SDK turns throws into isError results. */
function tool(name: string, fn: (args: any) => Promise<ToolResult>) {
  return async (args: any) => {
    try {
      return await fn(args ?? {})
    } catch (e: any) {
      const message = String(e?.message ?? e)
      if (message.startsWith(`${name}:`) || message.startsWith(`${name} `)) throw e instanceof Error ? e : new Error(message)
      throw new Error(`${name}: ${message}`)
    }
  }
}

async function resolveSerial(value: unknown): Promise<string> {
  const wanted = String(value ?? "").trim()
  if (wanted) {
    try {
      return checkSerial(wanted)
    } catch {
      throw new Error(`pick a device serial (see devices) — "${wanted}" isn't one`)
    }
  }
  const android = (await listDevices()).devices.filter((d) => d.state === "device").map((d) => d.serial)
  if (android.length === 1) return android[0]
  const sims = (await listSims()).sims.filter((s) => s.booted).map((s) => s.udid)
  if (!android.length && sims.length === 1) return sims[0]
  const all = [...android, ...sims]
  if (!all.length) throw new Error("no device is connected — list with emulator_list / sim_list, start one with emulator_start / sim_start, or plug in a phone (adb devices)")
  throw new Error(`several devices are connected (${all.join(", ")}) — pass serial`)
}

async function densityOf(serial: string, toolName: string): Promise<number> {
  if (isSimulator(serial)) return 0
  try {
    const parsed = parseWmDensity(await adbShell(toolName, serial, ["wm", "density"], { timeoutMs: 8000 }))
    return parsed.override ?? parsed.physical ?? 420
  } catch {
    return 420
  }
}

async function screenSizeOf(serial: string, toolName: string): Promise<{ width: number; height: number }> {
  const size = parseWmSize(await adbShell(toolName, serial, ["wm", "size"], { timeoutMs: 8000 }))
  const px = size.override ?? size.physical
  if (!px) throw new Error(`${toolName} ${serial}: couldn't read the screen size (wm size)`)
  return px
}

/** The current (rotated) display size: `wm size` is the panel size, input coordinates follow rotation. */
async function displaySizeOf(serial: string, toolName: string): Promise<{ width: number; height: number }> {
  try {
    const out = await adbShell(toolName, serial, ["dumpsys", "window", "displays"], { timeoutMs: 8000, maxBytes: 2 * 1024 * 1024 })
    const size = parseDisplaySize(out)
    if (size) return size
  } catch { /* older/odder builds: fall back to wm size */ }
  return screenSizeOf(serial, toolName)
}

async function focusedWindow(serial: string, toolName: string): Promise<string | null> {
  if (isSimulator(serial)) return null
  try {
    return parseFocus(await adbShell(toolName, serial, ["dumpsys", "window"], { timeoutMs: 8000, maxBytes: 2 * 1024 * 1024 }))
  } catch {
    return null
  }
}

/** The launcher activity: `am start -a MAIN -c LAUNCHER -p pkg` doesn't resolve on Android 16. */
async function resolveLauncher(serial: string, appId: string, toolName: string): Promise<string> {
  const component = parseComponent(await adbText(toolName, serial, ["shell", ...resolveActivityArgs(appId)], { timeoutMs: 10_000 }).catch(() => ""))
  if (!component) throw new Error(`can't resolve the launcher activity for ${appId} — pass activity (e.g. ${appId}/.MainActivity)`)
  return component
}

async function readWindow(serial: string, toolName: string) {
  const [sizeOut, densityOut] = await Promise.all([
    adbShell(toolName, serial, ["wm", "size"], { timeoutMs: 8000 }),
    adbShell(toolName, serial, ["wm", "density"], { timeoutMs: 8000 }),
  ])
  const size = parseWmSize(sizeOut)
  const density = parseWmDensity(densityOut)
  return { size, density, effective: effectiveWindow(size, density) }
}

async function restoreWindow(serial: string, before: Awaited<ReturnType<typeof readWindow>>, toolName: string) {
  const px = before.size.override
  const dpi = before.density.override
  await adbShell(toolName, serial, px ? ["wm", "size", `${px.width}x${px.height}`] : WINDOW_RESET_ARGS.size).catch(() => "")
  await adbShell(toolName, serial, dpi != null ? ["wm", "density", String(dpi)] : WINDOW_RESET_ARGS.density).catch(() => "")
}

async function treeOf(serial: string, toolName: string): Promise<UiNode> {
  if (isSimulator(serial)) throw NOT_IOS(toolName, "accessibility-tree")
  return parseUiDump(await dumpUiXml(toolName, serial))
}

/** A selector or point argument → screen px (selector resolution needs the current UI dump). */
async function pointOf(serial: string, value: unknown, toolName: string): Promise<{ x: number; y: number }> {
  if (value && typeof value === "object" && !Array.isArray(value)) {
    const p = value as { x?: unknown; y?: unknown }
    const x = Number(p.x)
    const y = Number(p.y)
    if (!Number.isFinite(x) || !Number.isFinite(y)) throw new Error("point needs numeric x and y")
    return { x: Math.round(x), y: Math.round(y) }
  }
  const sel = parseSelector(value)
  const node = chooseNode(await treeOf(serial, toolName), sel, { density: await densityOf(serial, toolName) })
  return centerOf(node)
}

const cap = (text: string, max: number) => text.length > max ? `… (output capped at ${max} chars)\n${text.slice(-max)}` : text

async function newestApk(root: string, variant: string): Promise<{ path: string; at: number } | null> {
  let best: { path: string; at: number } | null = null
  for (const base of [root, join(root, "android")]) {
    const dir = join(base, "app", "build", "outputs", "apk", variant)
    if (!existsSync(dir)) continue
    for (const file of readdirSync(dir)) {
      if (!file.endsWith(".apk")) continue
      const path = join(dir, file)
      const at = statSync(path).mtimeMs
      if (!best || at > best.at) best = { path, at }
    }
  }
  return best
}

function envWindows(sizeOut: string, densityOut: string): string {
  return `${sizeOut.replace(/\s+/g, " ").trim()} / ${densityOut.replace(/\s+/g, " ").trim()}`
}

const server = new McpServer({ name: "opencode-mobile-device", version: VERSION })

// ── Devices + inspection ────────────────────────────────────────────────────────────────────────

server.registerTool("devices", {
  title: "List devices",
  description: "Android devices/emulators from adb and iOS simulators from simctl. serial, kind, state, model/name.",
  inputSchema: {},
}, tool("devices", async () => {
  const { adb, devices } = await listDevices()
  const sims = await listSims()
  const lines: string[] = []
  for (const d of devices) lines.push(`${d.serial}\tandroid\t${d.state}\t${d.model ?? "?"}\t${d.transport}`)
  for (const s of sims.sims) lines.push(`${s.udid}\tsim\t${s.booted ? "booted" : s.state.toLowerCase()}\t${s.name}\t${s.runtime}`)
  if (!adb) lines.unshift("adb: not found — install Android platform-tools (or set OC_HELPER_ADB)")
  else if (!devices.length) lines.push("android: no devices")
  if (!sims.xcode) lines.push("iOS: Xcode/simctl isn't available on this Mac")
  else if (!sims.sims.length) lines.push("iOS: no available simulators")
  if (lines.every((l) => /^(android:|iOS:|adb:)/.test(l))) lines.push("Start one: emulator_start avd=<name> (emulator_list) or sim_start udid=<udid> (sim_list).")
  return { content: [t(lines.join("\n"))] }
}))

server.registerTool("snapshot", {
  title: "Snapshot the screen",
  description: "Compact accessibility tree (bounds in dp, capped nodes) plus a PNG downscaled to maxWidth. One call to see what the app shows.",
  inputSchema: {
    serial: z.string().optional().describe("Device serial/UDID; defaults to the only connected device"),
    maxWidth: z.number().optional().describe("Image width in px (200–2400, default 720)"),
    maxNodes: z.number().optional().describe("Tree node cap (default 200)"),
    selector: selection.optional(),
  },
}, tool("snapshot", async (args) => {
  const serial = await resolveSerial(args.serial)
  const maxWidth = clamp(Number(args.maxWidth ?? 720), 200, 2400)
  const maxNodes = clamp(Number(args.maxNodes ?? 200), 1, 1000)
  const sim = isSimulator(serial)
  const density = await densityOf(serial, "snapshot")
  const [tree, shot] = await Promise.allSettled([
    sim ? Promise.reject(NOT_IOS("snapshot", "accessibility-tree")) : dumpUiXml("snapshot", serial).then(parseUiDump),
    screenshotPng("snapshot", serial, maxWidth),
  ])
  if (tree.status === "rejected" && shot.status === "rejected") {
    throw new Error(`snapshot ${serial}: ${tree.reason?.message ?? tree.reason} / ${shot.reason?.message ?? shot.reason}`)
  }
  const parts: string[] = [`${sim ? "sim" : "android"} ${serial}`]
  if (tree.status === "fulfilled") {
    const dump = args.selector ? dumpTree(tree.value, { selector: parseSelector(args.selector), maxNodes, density }) : dumpTree(tree.value, { maxNodes, density })
    parts.push(`tree: ${dump.text.split("\n").length} lines${args.selector ? ` (${dump.matched} matches for ${selectorLabel(parseSelector(args.selector))})` : ""}, density ${density || "n/a"}`, dump.text)
  } else {
    parts.push(`tree: unavailable (${tree.reason?.message ?? tree.reason})`)
  }
  if (shot.status === "fulfilled") {
    const s = shot.value
    parts.push(`image: ${s.width}×${s.height}px${s.note ? ` (${s.note})` : ""}`)
    return { content: [t(parts.join("\n")), image(s.png)] }
  }
  parts.push(`image: unavailable (${shot.reason?.message ?? shot.reason})`)
  return { content: [t(parts.join("\n"))] }
}))

server.registerTool("ui_dump", {
  title: "UI tree",
  description: "The accessibility tree only, no image. selector keeps matching nodes and their ancestors; maxNodes caps the output.",
  inputSchema: {
    serial: z.string().optional(),
    selector: selection.optional(),
    maxNodes: z.number().optional().describe("Node cap (default 200)"),
  },
}, tool("ui_dump", async (args) => {
  const serial = await resolveSerial(args.serial)
  const density = await densityOf(serial, "ui_dump")
  const root = parseUiDump(await dumpUiXml("ui_dump", serial))
  const dump = dumpTree(root, {
    selector: args.selector ? parseSelector(args.selector) : undefined,
    maxNodes: clamp(Number(args.maxNodes ?? 200), 1, 1000),
    density,
  })
  const header = `${serial} · ${dump.text.split("\n").length} lines · density ${density || "n/a"}${args.selector ? ` · ${dump.matched} matches` : ""}`
  return { content: [t(`${header}\n${dump.text}`)] }
}))

server.registerTool("screenshot", {
  title: "Screenshot",
  description: "PNG of the current screen (downscaled to maxWidth when sips is available).",
  inputSchema: {
    serial: z.string().optional(),
    maxWidth: z.number().optional().describe("Image width in px (200–2400, default 720)"),
  },
}, tool("screenshot", async (args) => {
  const serial = await resolveSerial(args.serial)
  const shot = await screenshotPng("screenshot", serial, clamp(Number(args.maxWidth ?? 720), 200, 2400))
  return { content: [t(`${serial}: ${shot.width}×${shot.height}px${shot.note ? ` (${shot.note})` : ""}`), image(shot.png)] }
}))

// ── Actions ────────────────────────────────────────────────────────────────────────────────────

async function tapPoint(serial: string, selector: unknown, toolName: string) {
  const sel = parseSelector(selector)
  const density = await densityOf(serial, toolName)
  const node = chooseNode(await treeOf(serial, toolName), sel, { density })
  return { node, density, point: centerOf(node) }
}

server.registerTool("tap", {
  title: "Tap",
  description: "Taps exactly one node matching selector (fails with candidates when 0 or 2+ match) and reports the focused window after the tap.",
  inputSchema: { serial: z.string().optional(), selector: selection },
}, tool("tap", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("tap", "touch-injection")
  const { node, density, point } = await tapPoint(serial, args.selector, "tap")
  await adbShell("tap", serial, ["input", "tap", String(point.x), String(point.y)])
  await sleep(250)
  const focus = await focusedWindow(serial, "tap")
  return { content: [t([`tapped ${describeNode(node, { density })} at (${point.x},${point.y})`, focus ? `focus: ${focus}` : "focus: unknown"].join("\n"))] }
}))

server.registerTool("long_press", {
  title: "Long press",
  description: "Long-presses the single node matching selector (same selection rules as tap).",
  inputSchema: {
    serial: z.string().optional(),
    selector: selection,
    ms: z.number().optional().describe("Hold duration in ms (200–5000, default 800)"),
  },
}, tool("long_press", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("long_press", "touch-injection")
  const { node, density, point } = await tapPoint(serial, args.selector, "long_press")
  const ms = clamp(Number(args.ms ?? 800), 200, 5000)
  await adbShell("long_press", serial, ["input", "swipe", String(point.x), String(point.y), String(point.x), String(point.y), String(ms)])
  await sleep(250)
  const focus = await focusedWindow(serial, "long_press")
  return { content: [t([`long-pressed ${describeNode(node, { density })} for ${ms} ms at (${point.x},${point.y})`, focus ? `focus: ${focus}` : "focus: unknown"].join("\n"))] }
}))

server.registerTool("swipe", {
  title: "Swipe",
  description: "Swipes between two points/selectors or in a direction (up/down/left/right = finger travel).",
  inputSchema: {
    serial: z.string().optional(),
    from: pointArg.optional(),
    to: pointArg.optional(),
    direction: z.enum(["up", "down", "left", "right"]).optional(),
    duration: z.number().optional().describe("Swipe duration in ms (50–5000, default 300)"),
  },
}, tool("swipe", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("swipe", "touch-injection")
  const from = args.from != null ? await pointOf(serial, args.from, "swipe") : undefined
  const to = args.to != null ? await pointOf(serial, args.to, "swipe") : undefined
  if (from && !to || to && !from) throw new Error("swipe needs both from and to, or a direction")
  const points = swipePoints(await screenSizeOf(serial, "swipe"), { from, to, direction: args.direction as Direction | undefined })
  const duration = clamp(Number(args.duration ?? 300), 50, 5000)
  await adbShell("swipe", serial, swipeArgs(points.from, points.to, duration))
  return { content: [t(`swiped (${points.from.x},${points.from.y}) → (${points.to.x},${points.to.y}) in ${duration} ms`)] }
}))

server.registerTool("pinch", {
  title: "Pinch (two fingers)",
  description: "Two-finger pinch/zoom around center: the pointers start startDistance apart and end endDistance apart, symmetrically, over durationMs. Spreading the fingers (start < end) zooms in; closing them zooms out. Injects through a control-only scrcpy server (adb input has no multi-touch), so it works on emulators and USB phones; needs scrcpy on the Mac.",
  inputSchema: {
    serial: z.string().optional(),
    center: z.object({ x: z.number(), y: z.number() }).optional().describe("Screen point in px (default: the screen centre)"),
    startDistance: z.number().optional().describe("Finger separation at the start in px (1–4000, default 200)"),
    endDistance: z.number().optional().describe("Finger separation at the end in px (1–4000, default 600; more than start zooms in)"),
    angle: z.number().optional().describe("Direction of the finger line in degrees, 0 = horizontal (default 0)"),
    durationMs: z.number().optional().describe("Gesture duration in ms (50–5000, default 300)"),
  },
}, tool("pinch", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("pinch", "multi-touch-injection")
  const size = await displaySizeOf(serial, "pinch")
  const plan = pinchPlan(size, {
    center: args.center,
    startDistance: args.startDistance,
    endDistance: args.endDistance,
    angle: args.angle,
    durationMs: args.durationMs,
  })
  const started = Date.now()
  const control = new ScrcpyControlSession(serial)
  try {
    await control.start()
    const at = Date.now()
    const send = (frame: (typeof plan.frames)[number]) => {
      for (const touch of frame.touches) control.send(scrcpyTouchMessage(touch.action, touch.pointer, touch, size))
    }
    send(plan.frames[0])
    for (const frame of plan.frames.slice(1)) {
      const wait = at + frame.atMs - Date.now()
      if (wait > 0) await sleep(wait)
      send(frame)
    }
    await sleep(60)
  } finally {
    await control.stop()
  }
  const lines = [
    `pinch ${serial}: ${plan.startDistance} → ${plan.endDistance} px at ${plan.angle}° around (${plan.center.x},${plan.center.y}) over ${plan.durationMs} ms`,
    `screen: ${size.width}×${size.height} · ${plan.frames.length} frames · scrcpy control-only (no video)`,
    `pointers: (${plan.start[0].x},${plan.start[0].y}) & (${plan.start[1].x},${plan.start[1].y}) → (${plan.end[0].x},${plan.end[0].y}) & (${plan.end[1].x},${plan.end[1].y})`,
  ]
  if (plan.clampedFrames) lines.push(`clamped: ${plan.clampedFrames} frame(s) had a finger on the screen edge (an end point leaves the display)`)
  lines.push(`took ${Date.now() - started} ms`)
  return { content: [t(lines.join("\n"))] }
}))

server.registerTool("type_text", {
  title: "Type text",
  description: "Types ASCII text into the focused field (adb input text; spaces become %s, newlines are rejected — use key enter).",
  inputSchema: {
    serial: z.string().optional(),
    text: z.string().describe("Text to type (no newlines/tabs, max 2000 chars)"),
  },
}, tool("type_text", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("type_text", "text-injection")
  const argv = typeTextCommand(args.text)
  await adbShell("type_text", serial, argv)
  return { content: [t(`typed ${String(args.text).length} chars`)] }
}))

server.registerTool("key", {
  title: "Key event",
  description: "Sends a named key: back, home, enter, tab, esc, delete, arrows, ctrl+<a-z|0-9>, f1–f12.",
  inputSchema: { serial: z.string().optional(), key: z.string().describe("back, home, enter, tab, esc, delete, up/down/left/right, ctrl+a, f1…") },
}, tool("key", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("key", "keyboard-injection")
  const command = keyCommand(args.key)
  await adbShell("key", serial, command.args)
  return { content: [t(`sent ${command.label}`)] }
}))

server.registerTool("wait_for", {
  title: "Wait for a node",
  description: "Polls the accessibility tree every 500 ms until selector matches (or disappears with gone=true).",
  inputSchema: {
    serial: z.string().optional(),
    selector: selection,
    timeoutMs: z.number().optional().describe("Timeout in ms (default 10000)"),
    gone: z.boolean().optional().describe("Wait until the node disappears instead"),
  },
}, tool("wait_for", async (args) => {
  const serial = await resolveSerial(args.serial)
  const sel = parseSelector(args.selector)
  const timeoutMs = clamp(Number(args.timeoutMs ?? 10000), 500, 120000)
  const gone = args.gone === true
  const started = Date.now()
  let lastError = ""
  while (Date.now() - started < timeoutMs) {
    try {
      const tree = await treeOf(serial, "wait_for")
      const match = dedupeMatches(findMatches(tree, sel).filter((m) => isVisible(m.node)))[0]
      if (!gone && match) {
        const density = await densityOf(serial, "wait_for")
        return { content: [t(`found after ${Date.now() - started} ms: ${describeNode(match.node, { density })}`)] }
      }
      if (gone && !match) return { content: [t(`gone after ${Date.now() - started} ms (${selectorLabel(sel)})`)] }
    } catch (e: any) {
      lastError = String(e?.message ?? e)
    }
    await sleep(500)
  }
  const state = gone ? `still matches ${selectorLabel(sel)}` : `no match for ${selectorLabel(sel)}`
  throw new Error(`timed out after ${timeoutMs} ms — ${state}${lastError ? ` (last error: ${cap(lastError, 200)})` : ""}`)
}))

// ── Logs ──────────────────────────────────────────────────────────────────────────────────────

server.registerTool("logcat", {
  title: "Logcat",
  description: "Recent logcat lines (bounded tail, then filtered by tag/level/sinceMs). Never the whole buffer.",
  inputSchema: {
    serial: z.string().optional(),
    tag: z.string().optional().describe("Tag substring, e.g. ReactNativeJS"),
    level: z.enum(["verbose", "debug", "info", "warn", "error", "fatal", "v", "d", "i", "w", "e", "f"]).optional(),
    sinceMs: z.number().optional().describe("Only lines from the last N ms (default 20000)"),
    maxLines: z.number().optional().describe("Line cap (default 200)"),
  },
}, tool("logcat", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("logcat", "logcat")
  const maxLines = clamp(Number(args.maxLines ?? 200), 1, 2000)
  const level = parseLogLevel(args.level)
  const sinceMs = clamp(Number(args.sinceMs ?? 20_000), 0, 3_600_000)
  if (args.tag != null && !/^[\w .\-:/]{1,64}$/.test(String(args.tag))) throw new Error("tag must be a short tag name (letters, digits, space, . _ - : /)")
  const out = await adbShell("logcat", serial, logcatArgs({ maxLines }), { timeoutMs: 20_000, maxBytes: 8 * 1024 * 1024 })
  const lines = filterLogcat(out.split("\n"), { tag: args.tag, level, sinceMs, maxLines })
  const header = `logcat ${serial}: ${lines.lines.length} lines (${lines.dropped} filtered, ${lines.parsed} parsed, last ${Math.round(sinceMs / 1000)} s, level ≥ ${level}${args.tag ? `, tag ~ ${args.tag}` : ""})`
  return { content: [t(`${header}${lines.lines.length ? `\n${lines.lines.join("\n")}` : "\n(no matching lines)"}`)] }
}))

server.registerTool("crashes", {
  title: "Crashes",
  description: "FATAL EXCEPTION / ANR blocks and process deaths from the recent logcat, capped.",
  inputSchema: {
    serial: z.string().optional(),
    sinceMs: z.number().optional().describe("Look back N ms (default 60000)"),
    maxLines: z.number().optional().describe("Line cap (default 120)"),
  },
}, tool("crashes", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("crashes", "logcat")
  const sinceMs = clamp(Number(args.sinceMs ?? 60_000), 0, 3_600_000)
  const maxLines = clamp(Number(args.maxLines ?? 120), 1, 500)
  const out = await adbShell("crashes", serial, logcatArgs({ maxLines: 400 }), { timeoutMs: 20_000, maxBytes: 8 * 1024 * 1024 })
  const filtered = filterLogcat(out.split("\n"), { level: "V", sinceMs, maxLines: 2000 })
  const crashes = crashesFrom(filtered.lines, { maxLines })
  if (!crashes.count) return { content: [t(`crashes ${serial}: none in the last ${Math.round(sinceMs / 1000)} s`)] }
  return { content: [t(`crashes ${serial}: ${crashes.count} block(s)\n${crashes.lines.join("\n")}`)] }
}))

// ── Lifecycle ──────────────────────────────────────────────────────────────────────────────────

server.registerTool("emulator_list", {
  title: "Android emulators",
  description: "AVDs from `emulator -list-avds` plus the serial each running one has, and any start in progress.",
  inputSchema: {},
}, tool("emulator_list", async () => {
  const { avds, avdslim, emulator } = await listAvds()
  const starting = emulators.statuses()
  const lines = avds.map((a) => `${a.name}\t${a.serial ?? "-"}\t${a.serial ? "booted" : "stopped"}`)
  for (const s of starting) lines.push(`${s.avd}\t-\t${s.state} via ${s.via}${s.message ? ` (${s.message})` : ""}`)
  if (!emulator) lines.unshift("The Android emulator isn't installed (no emulator binary found)")
  lines.push(`avdslim: ${avdslim ? "available" : "not installed (slower, higher-memory starts)"}`)
  if (avds.length === 0) lines.push("No AVDs — create one in Android Studio's Device Manager.")
  return { content: [t(lines.join("\n"))] }
}))

server.registerTool("emulator_start", {
  title: "Start an emulator",
  description: "Starts an AVD (avdslim when installed), waits for adb to see it and sys.boot_completed=1 (180 s max), returns the serial.",
  inputSchema: {
    avd: z.string().describe("AVD name from emulator_list"),
    coldBoot: z.boolean().optional().describe("Ignore the snapshot and cold boot"),
    headless: z.boolean().optional().describe("No emulator window (default true)"),
  },
}, tool("emulator_start", async (args) => {
  const avd = String(args.avd ?? "").trim()
  if (!avd) throw new Error("avd is required (see emulator_list)")
  const deadline = Date.now() + 180_000
  const started = await emulators.start(avd, { headless: args.headless !== false, cold: args.coldBoot === true, ram: 1536, slim: true })
  let serial: string | null = null
  while (Date.now() < deadline) {
    serial = (await listAvds()).avds.find((a) => a.name === avd)?.serial ?? null
    if (serial) break
    await sleep(2000)
  }
  if (!serial) throw new Error(`${avd} didn't appear in adb within 180 s (started via ${started.via})`)
  const booted = await waitForBoot(serial, Math.max(2000, deadline - Date.now()), "emulator_start")
  if (!booted) throw new Error(`${avd} (${serial}) didn't finish booting within 180 s`)
  return { content: [t(`${avd} → ${serial}\nbooted: sys.boot_completed=1 (via ${started.via})`)] }
}))

server.registerTool("emulator_stop", {
  title: "Stop an emulator",
  description: "Stops one emulator (avdslim stop or adb emu kill) and waits for adb to drop it.",
  inputSchema: { serial: z.string().describe("Emulator serial, e.g. emulator-5554") },
}, tool("emulator_stop", async (args) => {
  const serial = safeSerial("emulator_stop", String(args.serial ?? ""))
  const result = await emulators.stop(serial)
  return { content: [t(`${serial} stopped${result.output ? `: ${result.output}` : ""}`)] }
}))

server.registerTool("sim_list", {
  title: "iOS simulators",
  description: "Available iPhone/iPad simulators, boot state, runtime and (with simslim) memory.",
  inputSchema: {},
}, tool("sim_list", async () => {
  const { sims, simslim, xcode } = await listSims()
  if (!xcode) return { content: [t("Xcode/simctl isn't available on this Mac")] }
  const lines = sims.map((s) => `${s.udid}\t${s.state.toLowerCase()}\t${s.name}\t${s.runtime}${s.memory ? `\t${Math.round(s.memory / 1048576)} MB` : ""}`)
  for (const s of simulators.statuses()) lines.push(`${s.udid}\t${s.state} via ${s.via}${s.message ? ` (${s.message})` : ""}`)
  lines.push(`simslim: ${simslim ? "available" : "not installed"}`)
  return { content: [t(lines.join("\n"))] }
}))

server.registerTool("sim_start", {
  title: "Boot a simulator",
  description: "Boots an iOS simulator (simslim when installed, else simctl) and waits for it to report Booted (180 s max).",
  inputSchema: {
    udid: z.string().describe("Simulator UDID from sim_list"),
    slim: z.boolean().optional().describe("Use simslim's low-memory mode (default true when simslim is installed)"),
    window: z.boolean().optional().describe("Open Simulator.app on it"),
  },
}, tool("sim_start", async (args) => {
  const udid = String(args.udid ?? "").trim()
  if (!udid) throw new Error("udid is required (see sim_list)")
  const started = await simulators.start(udid, { slim: args.slim !== false, window: args.window === true })
  const deadline = Date.now() + 180_000
  while (Date.now() < deadline) {
    const sim = (await listSims()).sims.find((s) => s.udid === udid)
    if (sim?.booted) return { content: [t(`${sim.name} → ${udid}\nbooted via ${started.via}`)] }
    await sleep(2000)
  }
  throw new Error(`${started.name} (${udid}) didn't boot within 180 s (via ${started.via})`)
}))

server.registerTool("sim_stop", {
  title: "Shut down a simulator",
  description: "Shuts one simulator down (simslim shutdown or simctl shutdown).",
  inputSchema: { udid: z.string().describe("Simulator UDID") },
}, tool("sim_stop", async (args) => {
  const udid = String(args.udid ?? "").trim()
  await simulators.stop(udid)
  return { content: [t(`${udid} shut down`)] }
}))

// ── Install / launch ────────────────────────────────────────────────────────────────────────────

server.registerTool("install", {
  title: "Install an APK/app",
  description: "Android: adb install -r -t (absolute .apk path). iOS: simctl install (.app bundle). Returns Success/Failure + reason.",
  inputSchema: {
    serial: z.string().optional(),
    apk: z.string().describe("Absolute path to the .apk (Android) or .app bundle (simulator)"),
  },
}, tool("install", async (args) => {
  const serial = await resolveSerial(args.serial)
  const path = String(args.apk ?? "")
  if (!isAbsolute(path) || !existsSync(path)) throw new Error(`${path || "(no path)"} doesn't exist — pass an absolute path`)
  if (isSimulator(serial)) {
    await simctl("install", serial, ["install", serial, path], { timeoutMs: 120_000 })
    return { content: [t(`installed ${basename(path)} on ${serial}`)] }
  }
  if (!path.endsWith(".apk")) throw new Error("Android installs need an .apk file")
  const out = await adbText("install", serial, ["install", "-r", "-t", path], { timeoutMs: 180_000, maxBytes: 1024 * 1024 })
  const failure = /Failure \[(.+?)\]/.exec(out)?.[1]
  if (failure) throw new Error(`Failure [${failure}] — ${out.split("\n").slice(-3).join(" ")}`)
  if (!/Success/i.test(out)) throw new Error(`no Success in adb output: ${out.split("\n").slice(-3).join(" ")}`)
  return { content: [t(`installed ${basename(path)} on ${serial}\n${out.split("\n").slice(-2).join("\n")}`)] }
}))

server.registerTool("launch", {
  title: "Launch an app",
  description: "am start -W (returns launch time + focused window). route builds an oc:// VIEW intent (deep links arrive in phase 3); if nothing handles it, falls back to the plain activity and says so. iOS: simctl launch.",
  inputSchema: {
    serial: z.string().optional(),
    appId: z.string().describe("Package name (Android) or bundle id (simulator)"),
    activity: z.string().optional().describe("Android activity, e.g. com.example.app/.MainActivity (default: resolve the launcher)"),
    route: z.string().optional().describe("Deep-link path, e.g. chat/42 (oc:// is added)"),
    extras: z.record(z.string(), z.union([z.string(), z.number(), z.boolean()])).optional().describe("Android intent extras (--es/--ez/--ei)"),
  },
}, tool("launch", async (args) => {
  const serial = await resolveSerial(args.serial)
  const rawId = String(args.appId ?? "").trim()
  if (!rawId) throw new Error("appId is required")
  const route = args.route ? String(args.route) : null
  if (isSimulator(serial)) {
    const out = await simctl("launch", serial, ["launch", serial, rawId], { timeoutMs: 20_000 })
    const notes = ["extras and route aren't supported on iOS simulator (simctl has no intent API)"]
    return { content: [t(`launched ${rawId} on ${serial}: ${out || "ok"}${notes.map((n) => `\n${n}`).join("")}`)] }
  }
  const appId = checkAppId(rawId)
  let component = args.activity ? String(args.activity) : null
  if (!component && !route) component = await resolveLauncher(serial, appId, "launch")
  const extras = (args.extras ?? null) as Record<string, unknown> | null
  const plan = amStartPlan({ appId, component: route ? null : component, route, extras, wait: true })
  let out = await adbShell("launch", serial, plan.args, { timeoutMs: 20_000 })
  let result: AmStartResult = parseAmStart(out)
  let note = ""
  if (!result.ok && route) {
    const fallbackComponent = await resolveLauncher(serial, appId, "launch")
    const fallback = amStartPlan({ appId, component: fallbackComponent, route: null, extras, wait: true })
    out = await adbShell("launch", serial, fallback.args, { timeoutMs: 20_000 })
    result = parseAmStart(out)
    note = `\nroute ${plan.route} was ignored: deep links arrive in phase 3 — launched the plain activity instead`
  }
  if (!result.ok) throw new Error(`am start failed${result.error ? `: ${result.error}` : `: ${out.split("\n").slice(-4).join(" ")}`}`)
  await sleep(400)
  let focus = await focusedWindow(serial, "launch")
  if (!focus) {
    await sleep(600)
    focus = await focusedWindow(serial, "launch")
  }
  const lines = [
    `launched ${appId}${result.component ? ` (${result.component})` : ""}`,
    `launch: ${result.launchTimeMs ?? result.totalTimeMs ?? "?"} ms${result.totalTimeMs != null && result.launchTimeMs != null ? ` (total ${result.totalTimeMs} ms)` : ""}${result.launchState ? `, ${result.launchState}` : ""}`,
    focus ? `focus: ${focus}` : "focus: unknown",
  ]
  if (result.warning) lines.push(`warning: ${result.warning}`)
  return { content: [t(lines.join("\n") + note)] }
}))

server.registerTool("stop_app", {
  title: "Stop an app",
  description: "am force-stop (Android) or simctl terminate (simulator).",
  inputSchema: { serial: z.string().optional(), appId: z.string().describe("Package name or bundle id") },
}, tool("stop_app", async (args) => {
  const serial = await resolveSerial(args.serial)
  const appId = String(args.appId ?? "").trim()
  if (!appId) throw new Error("appId is required")
  if (isSimulator(serial)) {
    const message = await simctl("stop_app", serial, ["terminate", serial, appId], { timeoutMs: 20_000 }).catch((e: any) => String(e?.message ?? e))
    return { content: [t(`${appId}: ${/found nothing to terminate/i.test(message) ? "wasn't running" : message || "terminated"}`)] }
  }
  if (!/^[A-Za-z][\w.]*(\.[\w]+)+$/.test(appId)) throw new Error("appId must be a package name like com.example.app")
  await adbShell("stop_app", serial, ["am", "force-stop", appId])
  return { content: [t(`${appId} force-stopped on ${serial}`)] }
}))

server.registerTool("clear_data", {
  title: "Clear app data",
  description: "pm clear for one package (destructive for that app only; no confirmation prompt).",
  inputSchema: { serial: z.string().optional(), appId: z.string() },
}, tool("clear_data", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("clear_data")
  const appId = checkAppId(args.appId)
  const out = await adbShell("clear_data", serial, ["pm", "clear", appId], { timeoutMs: 20_000 })
  if (!/Success/i.test(out)) throw new Error(`${appId}: ${out || "pm clear returned nothing"}`)
  return { content: [t(`${appId}: data cleared`)] }
}))

server.registerTool("grant", {
  title: "Grant a permission",
  description: "pm grant for one runtime permission (Android only; grant at install time or via pm grant).",
  inputSchema: {
    serial: z.string().optional(),
    appId: z.string(),
    permission: z.string().describe("e.g. android.permission.POST_NOTIFICATIONS"),
  },
}, tool("grant", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("grant", "permission-grant")
  const appId = checkAppId(args.appId)
  const permission = String(args.permission ?? "").trim()
  if (!/^[A-Za-z][\w.]{2,150}$/.test(permission)) throw new Error("permission must look like android.permission.CAMERA")
  const out = await adbShell("grant", serial, ["pm", "grant", appId, permission], { timeoutMs: 20_000 })
  if (/error|exception|not allowed/i.test(out)) throw new Error(out.split("\n").slice(-2).join(" "))
  return { content: [t(`granted ${permission} to ${appId}`)] }
}))

// ── Window / appearance ────────────────────────────────────────────────────────────────────────

server.registerTool("set_window", {
  title: "Set window size",
  description: "Presets phone/tablet7/tablet10 (density 160, so px = dp) or explicit widthDp/heightDp/density; reset=true restores. Reports the effective dp and the 720/1000 breakpoint it hit. Rolls back both values when either fails.",
  inputSchema: {
    serial: z.string().optional(),
    preset: z.enum(["phone", "tablet7", "tablet10"]).optional(),
    widthDp: z.number().optional(),
    heightDp: z.number().optional(),
    density: z.number().optional().describe("dpi (72–640, default 160)"),
    reset: z.boolean().optional().describe("wm size reset + wm density reset"),
  },
}, tool("set_window", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("set_window")
  const before = await readWindow(serial, "set_window")
  if (args.reset) {
    await adbShell("set_window", serial, WINDOW_RESET_ARGS.size)
    await adbShell("set_window", serial, WINDOW_RESET_ARGS.density)
    const after = await readWindow(serial, "set_window")
    const e = after.effective
    return { content: [t(`window reset${e ? `: ${e.widthDp}×${e.heightDp} dp @ ${e.density} dpi → ${e.layout}` : ""}`)] }
  }
  const plan = windowPlan({ preset: args.preset ?? null, widthDp: args.widthDp, heightDp: args.heightDp, density: args.density })
  const argv = windowArgs(plan)
  try {
    await adbShell("set_window", serial, argv.size)
    await adbShell("set_window", serial, argv.density)
  } catch (e: any) {
    await restoreWindow(serial, before, "set_window")
    throw new Error(`${e?.message ?? e} — rolled back to the previous size/density`)
  }
  const after = await readWindow(serial, "set_window")
  const e = after.effective
  const [sizeOut, densityOut] = await Promise.all([
    adbShell("set_window", serial, ["wm", "size"], { timeoutMs: 8000 }),
    adbShell("set_window", serial, ["wm", "density"], { timeoutMs: 8000 }),
  ])
  const lines = [
    `window: ${e ? `${e.widthPx}×${e.heightPx} px @ ${e.density} dpi = ${e.widthDp}×${e.heightDp} dp → ${e.layout}` : "unknown"}`,
    `breakpoints: ≥720 dp tablet panes, ≥1000 dp three columns (got ${e?.widthDp ?? "?"} dp wide)`,
    `wm: ${envWindows(sizeOut, densityOut)}`,
  ]
  if (before.effective) lines.push(`before: ${before.effective.widthDp}×${before.effective.heightDp} dp @ ${before.effective.density}`)
  return { content: [t(lines.join("\n"))] }
}))

server.registerTool("rotate", {
  title: "Rotate",
  description: "portrait/landscape disables auto-rotate and sets user_rotation; auto re-enables auto-rotate. Android only.",
  inputSchema: {
    serial: z.string().optional(),
    orientation: z.enum(["portrait", "landscape", "auto"]),
  },
}, tool("rotate", async (args) => {
  const serial = await resolveSerial(args.serial)
  const target = String(args.orientation ?? "") as Rotation
  if (isSimulator(serial)) throw NOT_IOS("rotate")
  for (const argv of rotateCommands(target)) await adbShell("rotate", serial, argv)
  const [rotation, auto] = await Promise.all([
    adbShell("rotate", serial, ["settings", "get", "system", "user_rotation"], { timeoutMs: 8000 }),
    adbShell("rotate", serial, ["settings", "get", "system", "accelerometer_rotation"], { timeoutMs: 8000 }),
  ])
  return { content: [t(`${rotationLabel(rotation)} · auto-rotate ${auto.trim() === "1" ? "on" : "off"}`)] }
}))

server.registerTool("dark_mode", {
  title: "Dark mode",
  description: "Android: cmd uimode night yes|no. iOS: simctl ui appearance dark|light.",
  inputSchema: { serial: z.string().optional(), mode: z.enum(["on", "off"]) },
}, tool("dark_mode", async (args) => {
  const serial = await resolveSerial(args.serial)
  const on = args.mode === "on"
  if (isSimulator(serial)) {
    await simctl("dark_mode", serial, ["ui", serial, "appearance", on ? "dark" : "light"], { timeoutMs: 20_000 })
    return { content: [t(`${serial}: appearance ${on ? "dark" : "light"}`)] }
  }
  await adbShell("dark_mode", serial, darkModeArgs(on ? "on" : "off"))
  const state = parseNightMode(await adbShell("dark_mode", serial, ["cmd", "uimode", "night"], { timeoutMs: 8000 }))
  return { content: [t(`night mode: ${state == null ? (on ? "on" : "off") : state ? "on" : "off"}`)] }
}))

server.registerTool("font_scale", {
  title: "Font scale",
  description: "settings put system font_scale (0.85–2.0), or value=reset. Android only.",
  inputSchema: {
    serial: z.string().optional(),
    value: z.union([z.number(), z.literal("reset")]).describe("0.85–2.0, or reset"),
  },
}, tool("font_scale", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("font_scale")
  const value = fontScaleValue(args.value)
  await adbShell("font_scale", serial, fontScaleArgs(value))
  const current = await adbShell("font_scale", serial, ["settings", "get", "system", "font_scale"], { timeoutMs: 8000 })
  return { content: [t(`font_scale: ${current.trim() === "null" ? "default" : current.trim()}`)] }
}))

// ── Build & run ───────────────────────────────────────────────────────────────────────────────

server.registerTool("build_and_run", {
  title: "Build & run the project",
  description: "Detects Gradle / Expo / React Native (helper's detectRun), runs the build with capped output, then installs a produced APK and launches appId when given. Refuses while another build for the root is running (helper or MCP).",
  inputSchema: {
    root: z.string().describe("Absolute project folder"),
    serial: z.string().optional(),
    variant: z.string().optional().describe("APK variant for the lookup/install (default debug)"),
    task: z.string().optional().describe("Explicit Gradle task (e.g. assembleDebug); ignored for Expo/RN"),
    appId: z.string().optional().describe("Launch this package/bundle id after a successful build"),
    timeoutMs: z.number().optional().describe("Build timeout (default 900000, max 1800000)"),
  },
}, tool("build_and_run", async (args) => {
  const root = checkRoot(args.root)
  const serial = await resolveSerial(args.serial)
  const variant = String(args.variant ?? "debug").trim()
  if (!/^[A-Za-z0-9_-]{1,32}$/.test(variant)) throw new Error("variant must be a short name like debug or release")
  const task = args.task ? String(args.task) : null
  if (task && !/^[A-Za-z][\w:-]{0,80}$/.test(task)) throw new Error("task must be a Gradle task name")
  const timeoutMs = clamp(Number(args.timeoutMs ?? 900_000), 60_000, 1_800_000)
  const start = Date.now()
  const started = await runs.start(root, serial, { task })
  const done = await runs.wait(root, timeoutMs)
  const lines = runs.status(root, 2000).lines.map((l) => `${l.level === "error" ? "! " : ""}${l.text}`)
  const header = `build_and_run ${root}\n${started.command ?? "build"} · ${done.state}${done.exitCode != null ? ` (exit ${done.exitCode})` : ""} in ${Math.round((Date.now() - start) / 1000)} s`
  const body = `${header}\n${cap(lines.join("\n"), 15_000)}`
  if (done.state !== "succeeded") {
    const why = done.state === "running" ? ` — timed out after ${Math.round(timeoutMs / 1000)} s (it may still be running in the helper)` : ""
    return { content: [t(`${body}\nFAILED${why}`)], isError: true }
  }
  const notes: string[] = []
  if (isSimulator(serial)) {
    notes.push("iOS build handled by expo run:ios / react-native run-ios")
  } else {
    const apk = await newestApk(root, variant)
    const installs = task == null || /^install|^connected/i.test(task)
    if (apk && apk.at >= start && !installs) {
      const out = await adbText("build_and_run", serial, ["install", "-r", "-t", apk.path], { timeoutMs: 180_000, maxBytes: 1024 * 1024 })
      if (!/Success/i.test(out)) throw new Error(`the build succeeded but installing ${apk.path} failed: ${out.split("\n").slice(-2).join(" ")}`)
      notes.push(`installed ${apk.path}`)
    } else if (apk) {
      notes.push(`apk: ${apk.path}`)
    }
  }
  if (args.appId) {
    const rawId = String(args.appId).trim()
    if (isSimulator(serial)) notes.push(`launch ${rawId}: ${await simctl("build_and_run", serial, ["launch", serial, rawId], { timeoutMs: 20_000 })}`)
    else {
      const appId = checkAppId(rawId)
      const component = await resolveLauncher(serial, appId, "build_and_run")
      const result = parseAmStart(await adbShell("build_and_run", serial, amStartPlan({ appId, component, extras: null, wait: true }).args, { timeoutMs: 25_000 }))
      notes.push(result.ok ? `launched ${appId}${result.launchTimeMs != null || result.totalTimeMs != null ? ` (${result.launchTimeMs ?? result.totalTimeMs} ms)` : ""}` : `launched? ${result.error ?? "am start didn't report ok"}`)
    }
  }
  return { content: [t(`${body}${notes.length ? `\n${notes.join("\n")}` : ""}`)] }
}))

// ── WebView CDP ────────────────────────────────────────────────────────────────────────────────

server.registerTool("webview_targets", {
  title: "WebView targets",
  description: "Debuggable WebViews in an Android debug build (CDP): title, url and type, plus a CodeMirror/xterm label. Resolves the app pid, forwards an ephemeral port and removes it again.",
  inputSchema: {
    serial: z.string().optional(),
    appId: z.string().optional().describe("Package id (default dev.opencode.mobile)"),
    pid: z.number().optional().describe("App pid override (skips pidof)"),
  },
}, tool("webview_targets", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("webview_targets", "WebView devtools")
  const appId = appIdOrDefault(args.appId)
  const session = await openWebViewSession("webview_targets", serial, appId, args.pid)
  try {
    const pages = pageTargets(await enrichTargets(session.targets))
    if (!pages.length) throw noWebViewError(appId, `${session.targets.length} non-page target(s) at /json`)
    return { content: [t(`${serial} · ${appId} (pid ${session.pid}) · port ${session.port}\n${targetLines(pages)}`)] }
  } finally {
    await session.close()
  }
}))

server.registerTool("webview_eval", {
  title: "Evaluate in a WebView",
  description: "Runs a JS expression in a debuggable WebView and returns the value (8k cap). url is a substring of the URL or the label (editor/terminal) and required when several pages are open; awaitPromise resolves promises; a thrown error comes back as an Exception description.",
  inputSchema: {
    serial: z.string().optional(),
    appId: z.string().optional().describe("Package id (default dev.opencode.mobile)"),
    pid: z.number().optional().describe("App pid override (skips pidof)"),
    url: z.string().optional().describe("Substring of the target URL or label (required when more than one WebView is open)"),
    expression: z.string().describe("JavaScript expression, e.g. document.title"),
    awaitPromise: z.boolean().optional().describe("Await a returned promise (default true)"),
    timeoutMs: z.number().optional().describe("Eval timeout (default 15000, max 60000)"),
  },
}, tool("webview_eval", async (args) => {
  const serial = await resolveSerial(args.serial)
  if (isSimulator(serial)) throw NOT_IOS("webview_eval", "WebView devtools")
  const appId = appIdOrDefault(args.appId)
  const expression = String(args.expression ?? "")
  if (!expression.trim()) throw new Error("expression can't be empty")
  if (expression.length > 64_000) throw new Error("expression is larger than 64000 chars")
  const session = await openWebViewSession("webview_eval", serial, appId, args.pid)
  try {
    const pages = pageTargets(await enrichTargets(session.targets))
    if (!pages.length) throw noWebViewError(appId, `${session.targets.length} non-page target(s) at /json`)
    const target = pickTarget(pages, args.url)
    if (!target.wsUrl) throw noWebViewError(appId, "target has no WebSocket URL")
    const outcome = await evaluateExpression(target.wsUrl, expression, { awaitPromise: args.awaitPromise, timeoutMs: args.timeoutMs })
    const header = `${serial} · ${appId} (pid ${session.pid}) · ${target.label || target.title || target.url}${outcome.isException ? " · exception" : ""}`
    return { content: [t(`${header}\n${outcome.text || "(empty result)"}`)] }
  } finally {
    await session.close()
  }
}))

// ── Start ──────────────────────────────────────────────────────────────────────────────────────

const transport = new StdioServerTransport()
await server.connect(transport)
console.error(`opencode-mobile-device MCP ${VERSION} ready on stdio`)
