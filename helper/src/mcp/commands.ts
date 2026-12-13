// Pure command assembly + output parsing for the MCP server: input keys, swipes, `wm size`/`wm
// density`, `am start` intents, rotation, dark mode/font scale, logcat filtering and focus parsing.
// Everything returns argv arrays (the part after `adb shell`) or plain data, so tests can assert on
// them without a device.

export type LogLevel = "V" | "D" | "I" | "W" | "E" | "F"

export interface Point { x: number; y: number }
export interface Screen { width: number; height: number }

// ── Input ───────────────────────────────────────────────────────────────────────────────────────

const KEYS: Record<string, number> = {
  back: 4,
  home: 3,
  recents: 187,
  appswitch: 187,
  enter: 66,
  tab: 61,
  esc: 111,
  escape: 111,
  delete: 67,
  del: 67,
  backspace: 67,
  space: 62,
  menu: 82,
  search: 84,
  up: 19,
  down: 20,
  left: 21,
  right: 22,
  center: 23,
  power: 26,
  wakeup: 224,
  sleep: 223,
  volume_up: 24,
  volume_down: 25,
  play_pause: 85,
  media_next: 87,
  media_previous: 88,
  page_up: 92,
  page_down: 93,
  move_home: 122,
  move_end: 123,
}

const CTRL = 113

function letterCode(ch: string): number | null {
  const lower = ch.toLowerCase()
  if (lower >= "a" && lower <= "z") return 29 + (lower.charCodeAt(0) - 97)
  if (lower >= "0" && lower <= "9") return 7 + Number(lower)
  return null
}

/** `back`, `ctrl+a`, `ctrl+1`, `f1` … → an `input` argv (after `adb shell`). */
export function keyCommand(name: unknown): { args: string[]; label: string } {
  const raw = String(name ?? "").trim().toLowerCase()
  if (!raw) throw new Error("key needs a name (back, home, enter, tab, esc, delete, arrow, ctrl+a, f1…)")
  const f = /^f(\d{1,2})$/.exec(raw)
  if (f) {
    const n = Number(f[1])
    if (n < 1 || n > 12) throw new Error("F1–F12 only")
    return { args: ["input", "keyevent", String(130 + n)], label: `F${n}` }
  }
  const combo = /^ctrl\+(\S)$/.exec(raw)
  if (combo) {
    const code = letterCode(combo[1])
    if (!code) throw new Error("ctrl+<letter> or ctrl+<0-9> only")
    return { args: ["input", "keycombination", String(CTRL), String(code)], label: raw }
  }
  const code = KEYS[raw]
  if (code == null) throw new Error(`Unknown key "${name}" — use ${Object.keys(KEYS).join(", ")}, ctrl+<a-z|0-9> or f1–f12`)
  return { args: ["input", "keyevent", String(code)], label: raw }
}

/** `input text` takes one shell word: spaces are `%s` and shell metacharacters are backslashed. */
export function escapeInputText(text: unknown): string {
  const value = String(text ?? "")
  if (!value) throw new Error("text can't be empty")
  if (/[\r\n\t]/.test(value)) throw new Error("input text can't send line breaks or tabs — use key enter / key tab")
  if (value.length > 2000) throw new Error("text is longer than 2000 characters")
  return value.replace(/([\\'`"$&|;<>()[\]{}*?#~!])/g, "\\$1").replace(/ /g, "%s")
}

export function typeTextCommand(text: unknown): string[] {
  return ["input", "text", escapeInputText(text)]
}

export type Direction = "up" | "down" | "left" | "right"

/** Finger travel for a direction (content moves the other way), inset 25 % from each edge. */
export function swipePoints(screen: Screen, opts: { from?: Point; to?: Point; direction?: Direction }): { from: Point; to: Point } {
  if (opts.from && opts.to) return { from: clampPoint(opts.from, screen), to: clampPoint(opts.to, screen) }
  const dir = opts.direction ?? (opts.from ? null : opts.to ? null : "up")
  if (!dir) throw new Error("swipe needs both from and to, or a direction")
  const cx = Math.round(screen.width / 2)
  const cy = Math.round(screen.height / 2)
  const qx = Math.round(screen.width / 4)
  const qy = Math.round(screen.height / 4)
  const top = Math.min(qy, cy)
  const bottom = Math.max(screen.height - qy, cy + 1)
  switch (dir) {
    case "up": return { from: { x: cx, y: bottom }, to: { x: cx, y: top } }
    case "down": return { from: { x: cx, y: top }, to: { x: cx, y: bottom } }
    case "left": return { from: { x: Math.max(screen.width - qx, cx + 1), y: cy }, to: { x: Math.min(qx, cx - 1), y: cy } }
    case "right": return { from: { x: Math.min(qx, cx - 1), y: cy }, to: { x: Math.max(screen.width - qx, cx + 1), y: cy } }
  }
}

function clampPoint(p: Point, screen: Screen): Point {
  const x = Math.round(Number(p.x))
  const y = Math.round(Number(p.y))
  if (!Number.isFinite(x) || !Number.isFinite(y)) throw new Error("swipe points need numeric x and y")
  return { x: Math.min(Math.max(x, 0), screen.width - 1), y: Math.min(Math.max(y, 0), screen.height - 1) }
}

export function swipeArgs(from: Point, to: Point, durationMs?: number): string[] {
  const duration = Math.round(clamp(Number(durationMs ?? 300), 50, 5000))
  return ["input", "swipe", String(from.x), String(from.y), String(to.x), String(to.y), String(duration)]
}

export function clamp(value: number, lo: number, hi: number): number {
  return Number.isFinite(value) ? Math.min(hi, Math.max(lo, value)) : lo
}

// ── Window / density ────────────────────────────────────────────────────────────────────────────

export interface SizePair { width: number; height: number }

export function parseSize(value: string): SizePair | null {
  const m = /^(\d{2,5})x(\d{2,5})$/.exec(value.trim())
  return m ? { width: Number(m[1]), height: Number(m[2]) } : null
}

export function parseWmSize(out: string): { physical: SizePair | null; override: SizePair | null } {
  const physical = /Physical size:\s*(\d+x\d+)/.exec(out)
  const override = /Override size:\s*(\d+x\d+)/.exec(out)
  return { physical: physical ? parseSize(physical[1]) : null, override: override ? parseSize(override[1]) : null }
}

export function parseWmDensity(out: string): { physical: number | null; override: number | null } {
  const physical = /Physical density:\s*(\d+)/.exec(out)
  const override = /Override density:\s*(\d+)/.exec(out)
  return { physical: physical ? Number(physical[1]) : null, override: override ? Number(override[1]) : null }
}

export interface EffectiveWindow { widthPx: number; heightPx: number; density: number; widthDp: number; heightDp: number; layout: "phone" | "wide" | "wide-3pane" }

/** Width breakpoints are the app's: < 720 phone, ≥ 720 tablet split panes, ≥ 1000 three columns. */
export function layoutFor(widthDp: number): EffectiveWindow["layout"] {
  return widthDp < 720 ? "phone" : widthDp < 1000 ? "wide" : "wide-3pane"
}

export function effectiveWindow(size: { physical: SizePair | null; override: SizePair | null }, density: { physical: number | null; override: number | null }): EffectiveWindow | null {
  const px = size.override ?? size.physical
  const dpi = density.override ?? density.physical
  if (!px || !dpi) return null
  const widthDp = Math.round(px.width * 160 / dpi)
  const heightDp = Math.round(px.height * 160 / dpi)
  return { widthPx: px.width, heightPx: px.height, density: dpi, widthDp, heightDp, layout: layoutFor(widthDp) }
}

export const WINDOW_PRESETS: Record<string, { widthDp: number; heightDp: number; density: number }> = {
  phone: { widthDp: 411, heightDp: 891, density: 160 },
  tablet7: { widthDp: 960, heightDp: 600, density: 160 },
  tablet10: { widthDp: 1280, heightDp: 800, density: 160 },
}

export interface WindowPlan { preset: string | null; widthPx: number; heightPx: number; density: number; widthDp: number; heightDp: number; layout: EffectiveWindow["layout"] }

/**
 * Presets set density 160 so `wm size` is also the dp size. That makes the result exact and
 * idempotent: a 1280×800 override is 1280×800 dp, not a guess based on the device's panel.
 */
export function windowPlan(input: { preset?: string | null; widthDp?: number; heightDp?: number; density?: number }): WindowPlan {
  const preset = input.preset ? String(input.preset).toLowerCase() : null
  let widthDp: number
  let heightDp: number
  let density: number
  if (preset) {
    const p = WINDOW_PRESETS[preset]
    if (!p) throw new Error(`Unknown preset "${preset}" — use ${Object.keys(WINDOW_PRESETS).join(", ")} or widthDp/heightDp`)
    widthDp = p.widthDp
    heightDp = p.heightDp
    density = p.density
  } else {
    widthDp = Math.round(Number(input.widthDp))
    heightDp = Math.round(Number(input.heightDp))
    density = Math.round(Number(input.density ?? 160))
    if (!(widthDp >= 200 && widthDp <= 3000) || !(heightDp >= 200 && heightDp <= 3000)) throw new Error("widthDp and heightDp must be 200–3000")
    if (!(density >= 72 && density <= 640)) throw new Error("density must be 72–640")
  }
  const widthPx = Math.round(widthDp * density / 160)
  const heightPx = Math.round(heightDp * density / 160)
  return { preset, widthPx, heightPx, density, widthDp, heightDp, layout: layoutFor(widthDp) }
}

export function windowArgs(plan: WindowPlan): { size: string[]; density: string[] } {
  return { size: ["wm", "size", `${plan.widthPx}x${plan.heightPx}`], density: ["wm", "density", String(plan.density)] }
}

export const WINDOW_RESET_ARGS = { size: ["wm", "size", "reset"], density: ["wm", "density", "reset"] }

// ── Rotation, dark mode, font scale ─────────────────────────────────────────────────────────────

export type Rotation = "portrait" | "landscape" | "auto"

/** Auto-rotate off + user_rotation is the only reliable way to rotate a running app. */
export function rotateCommands(target: Rotation): string[][] {
  if (target === "auto") return [["settings", "put", "system", "accelerometer_rotation", "1"]]
  if (target !== "portrait" && target !== "landscape") throw new Error("rotate takes portrait, landscape or auto")
  return [
    ["settings", "put", "system", "accelerometer_rotation", "0"],
    ["settings", "put", "system", "user_rotation", target === "portrait" ? "0" : "1"],
  ]
}

export function rotationLabel(value: string | number): string {
  const v = String(value).trim()
  return v === "0" ? "portrait (0°)" : v === "1" ? "landscape (90°)" : v === "2" ? "reverse portrait (180°)" : v === "3" ? "reverse landscape (270°)" : `unknown (${v})`
}

export function darkModeArgs(mode: "on" | "off"): string[] {
  return ["cmd", "uimode", "night", mode === "on" ? "yes" : "no"]
}

export function parseNightMode(out: string): boolean | null {
  if (/Night mode:\s*yes/i.test(out)) return true
  if (/Night mode:\s*no/i.test(out)) return false
  return null
}

export function fontScaleValue(value: unknown): number | "reset" {
  if (value == null || value === "" || String(value).toLowerCase() === "reset") return "reset"
  const n = Number(value)
  if (!Number.isFinite(n) || n < 0.85 || n > 2) throw new Error("font_scale must be 0.85–2.0 (or reset)")
  return Math.round(n * 100) / 100
}

export function fontScaleArgs(value: number | "reset"): string[] {
  return value === "reset" ? ["settings", "delete", "system", "font_scale"] : ["settings", "put", "system", "font_scale", String(value)]
}

// ── Intents ─────────────────────────────────────────────────────────────────────────────────────

export const APP_ID = /^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$/
export const COMPONENT = /^[A-Za-z][\w.]*\/[\w.$]+$/

export function checkAppId(appId: unknown): string {
  const v = String(appId ?? "").trim()
  if (!APP_ID.test(v)) throw new Error("appId must be a package name like com.example.app")
  return v
}

export function resolveActivityArgs(appId: string): string[] {
  return ["cmd", "package", "resolve-activity", "--brief", appId]
}

/** Last `pkg/Activity` line from `cmd package resolve-activity --brief`. */
export function parseComponent(out: string): string | null {
  const lines = out.split("\n").map((l) => l.trim()).filter((l) => COMPONENT.test(l))
  return lines.length ? lines[lines.length - 1] : null
}

const SCHEME = /^[A-Za-z][\w+.-]*:\/\/\S{1,500}$/

export function routeUri(route: unknown): string {
  const raw = String(route ?? "").trim()
  if (!raw) throw new Error("route can't be empty")
  const uri = /^[A-Za-z][\w+.-]*:\/\//.test(raw) ? raw : `oc://${raw.replace(/^\/+/, "")}`
  if (!SCHEME.test(uri)) throw new Error("route must be a short path or an absolute URL")
  return uri
}

export interface AmStartInput {
  appId: string
  component?: string | null
  route?: string | null
  extras?: Record<string, unknown> | null
  wait?: boolean
}

export interface AmStartPlan { args: string[]; component: string | null; route: string | null }

/** `am start` argv: a component when known, a VIEW intent for a route, else MAIN/LAUNCHER + package. */
export function amStartPlan(input: AmStartInput): AmStartPlan {
  const appId = checkAppId(input.appId)
  const route = input.route ? routeUri(input.route) : null
  let component = input.component ? String(input.component).trim() : null
  if (component && !COMPONENT.test(component)) throw new Error("activity must look like com.example.app/.MainActivity")
  if (component) {
    const [pkg, activity] = component.split("/")
    // `am start -n pkg/<Class>` needs a leading dot for a relative class; full names pass through.
    if (!activity.includes(".")) component = `${pkg}/.${activity}`
  }
  const args = ["am", "start", ...(input.wait === false ? [] : ["-W"])]
  if (route) args.push("-a", "android.intent.action.VIEW", "-d", route)
  if (component) args.push("-n", component)
  else if (!route) args.push("-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-p", appId)
  else args.push("-p", appId)
  const extras = input.extras ?? {}
  const entries = Object.entries(extras).slice(0, 20)
  for (const [key, value] of entries) {
    if (!/^[\w.]{1,64}$/.test(key)) throw new Error(`extra "${key}" has an invalid name`)
    if (typeof value === "boolean") args.push("--ez", key, String(value))
    else if (Number.isInteger(value)) args.push("--ei", key, String(value))
    else if (typeof value === "number") args.push("--ef", key, String(value))
    else args.push("--es", key, String(value).slice(0, 2000))
  }
  return { args, component, route }
}

export interface AmStartResult {
  ok: boolean
  status: string | null
  component: string | null
  launchState: string | null
  launchTimeMs: number | null
  totalTimeMs: number | null
  warning: string | null
  error: string | null
}

export function parseAmStart(out: string): AmStartResult {
  const status = /Status:\s*(\w+)/.exec(out)?.[1] ?? null
  const error = /(?:^|\n)Error:\s*(.+)/.exec(out)?.[1]?.trim() ?? null
  const warning = /Warning:\s*(.+)/.exec(out)?.[1]?.trim() ?? null
  const component = /Activity:\s*(\S+)/.exec(out)?.[1] ?? /cmp=([^\s}]+)/.exec(out)?.[1] ?? null
  const launchTimeMs = Number(/LaunchTime:\s*(\d+)/.exec(out)?.[1] ?? NaN)
  const totalTimeMs = Number(/TotalTime:\s*(\d+)/.exec(out)?.[1] ?? NaN)
  return {
    ok: (status === "ok" || (!status && !error)) && !error,
    status,
    component,
    launchState: /LaunchState:\s*(\w+)/.exec(out)?.[1] ?? null,
    launchTimeMs: Number.isFinite(launchTimeMs) ? launchTimeMs : null,
    totalTimeMs: Number.isFinite(totalTimeMs) ? totalTimeMs : null,
    warning,
    error,
  }
}

/** `dumpsys window` → the focused window's component (`com.pkg/.Activity`). */
export function parseFocus(out: string): string | null {
  const current = /mCurrentFocus=Window\{\S+\s+\S+\s+([^\s}]+)/.exec(out)?.[1]
  if (current && current !== "null") return current
  const app = /mFocusedApp=ActivityRecord\{\S+\s+\S+\s+([^\s}]+)/.exec(out)?.[1]
  return app && app !== "null" ? app : null
}

// ── Logcat ──────────────────────────────────────────────────────────────────────────────────────

const LEVELS: Record<string, LogLevel> = { v: "V", d: "D", i: "I", w: "W", e: "E", f: "F", verbose: "V", debug: "D", info: "I", warn: "W", warning: "W", error: "E", fatal: "F" }
const LEVEL_RANK: Record<LogLevel, number> = { V: 0, D: 1, I: 2, W: 3, E: 4, F: 5 }

export function parseLogLevel(value: unknown): LogLevel {
  const v = String(value ?? "I").trim().toLowerCase()
  const level = LEVELS[v]
  if (!level) throw new Error("level must be verbose, debug, info, warn, error or fatal")
  return level
}

export interface LogcatOptions { tag?: string | null; level?: LogLevel; sinceMs?: number; maxLines?: number }

/** `threadtime` carries timestamps, so `sinceMs` can be honoured instead of guessed. */
export function logcatArgs(opts: LogcatOptions = {}): string[] {
  const maxLines = clamp(Number(opts.maxLines ?? 200), 1, 2000)
  const tail = String(clamp(maxLines * 40, 200, 6000))
  return ["logcat", "-d", "-v", "threadtime", "-t", tail]
}

export interface LogLine { level: LogLevel; tag: string; text: string; message: string; minutes: number | null }

const THREADTIME = /^(\d\d)-(\d\d) (\d\d):(\d\d):(\d\d)\.\d+\s+\d+\s+\d+\s+([VDIWEF])\s+(.*?)\s*:\s?(.*)$/
const BRIEF = /^([VDIWEF])\/(.*?)\s*\(\s*\d+\):\s?(.*)$/

export function parseLogLine(raw: string): LogLine | null {
  const line = raw.replace(/\r$/, "")
  const t = THREADTIME.exec(line)
  if (t) {
    const minutes = Number(t[3]) * 60 + Number(t[4]) + Number(t[5]) / 60
    const tag = t[7]
    return { level: t[6] as LogLevel, tag, text: tag ? `${tag}: ${t[8]}` : t[8], message: t[8], minutes }
  }
  const b = BRIEF.exec(line)
  if (b) return { level: b[1] as LogLevel, tag: b[2], text: b[2] ? `${b[2]}: ${b[3]}` : b[3], message: b[3], minutes: null }
  return null
}

export interface LogFilter { tag?: string | null; level?: LogLevel; sinceMs?: number; maxLines?: number }

/** Filtered tail: tag substring, minimum level, and at most `sinceMs` behind the newest line. */
export function filterLogcat(lines: string[], opts: LogFilter = {}): { lines: string[]; parsed: number; dropped: number } {
  const min = LEVEL_RANK[parseLogLevel(opts.level ?? "I")]
  const tag = opts.tag ? String(opts.tag).toLowerCase() : null
  const sinceMs = Math.max(0, Number(opts.sinceMs ?? 20_000))
  const maxLines = clamp(Number(opts.maxLines ?? 200), 1, 2000)
  const rows = lines.map((raw) => ({ raw: raw.replace(/\r$/, ""), line: parseLogLine(raw) })).filter((r) => r.line) as { raw: string; line: LogLine }[]
  let newest = 0
  for (const { line } of rows) {
    if (line.minutes == null) continue
    // Midnight rollover: a line "before" the newest one is from the previous day.
    const m = newest > 0 && line.minutes < newest - 720 ? line.minutes + 1440 : line.minutes
    if (m > newest) newest = m
  }
  const kept = rows.filter(({ line }) => {
    if (LEVEL_RANK[line.level] < min) return false
    if (tag && !line.tag.toLowerCase().includes(tag)) return false
    if (sinceMs > 0 && line.minutes != null && newest > 0) {
      const m = line.minutes < newest - 720 ? line.minutes + 1440 : line.minutes
      if ((newest - m) * 60_000 > sinceMs) return false
    }
    return true
  })
  return { lines: kept.slice(-maxLines).map((r) => r.raw), parsed: rows.length, dropped: rows.length - kept.length }
}

const CRASH_START = /FATAL EXCEPTION|ANR in /
const CRASH_LINE = /has died/
const STACK_FRAME = /^\s*at\s|^Caused by:|^Process:|^\w[\w.$]*(Exception|Error|Throwable)\b|^\s*\.\.\. \d+ more/

/** FATAL/ANR blocks (the exception + a few frames) and process deaths, capped. */
export function crashesFrom(lines: string[], opts: { maxLines?: number } = {}): { lines: string[]; count: number } {
  const maxLines = clamp(Number(opts.maxLines ?? 120), 1, 500)
  const out: string[] = []
  let block = 0
  let count = 0
  for (const raw of lines) {
    const line = raw.replace(/\r$/, "")
    const parsed = parseLogLine(line)
    const text = parsed?.message ?? line
    if (CRASH_START.test(text)) {
      count++
      block = 12
      out.push(line)
      continue
    }
    if (block > 0 && STACK_FRAME.test(text)) {
      out.push(line)
      block--
      continue
    }
    block = 0
    if (CRASH_LINE.test(text)) {
      count++
      out.push(line)
    }
    if (out.length >= maxLines) break
  }
  return { lines: out.slice(0, maxLines), count }
}
