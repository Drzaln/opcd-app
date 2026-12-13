// CDP bridge for the app's debug WebViews: the CodeMirror editor page and the xterm terminal page.
//
// The helper forwards an ephemeral local port to the app process's
// `localabstract:webview_devtools_remote_<pid>` socket, reads `/json`, picks a target and speaks
// Runtime.evaluate over the target's WebSocket. The forward is always removed again.
//
// Everything is bounded: pidof/forward/GET have timeouts, `/json` and eval results are capped, and a
// release build (no devtools socket) gets a message that says to enable a debug build.
import { WebSocket } from "ws"
import { checkAppId } from "./commands.ts"
import { adbText } from "./deviceExec.ts"

export interface CdpTarget { id: string; type: string; title: string; url: string; wsUrl: string | null; label?: string }
export interface EvalOutcome { text: string; isException: boolean }
export interface WebViewSession { pid: number; port: number; targets: CdpTarget[]; close(): Promise<void> }

export const DEFAULT_APP = "dev.opencode.mobile"
const MAX_OUT = 8 * 1024
const MAX_JSON = 2 * 1024 * 1024
const CONNECT_MS = 10_000

const cap = (text: string, max: number) => text.length > max ? `${text.slice(0, max)}…` : text

export const appIdOrDefault = (value: unknown): string => checkAppId(String(value ?? "").trim() || DEFAULT_APP)

/** A release build has no WebView devtools socket; every "can't find it" path says why. */
export function noWebViewError(appId: string, detail?: string): Error {
  const why = detail ? ` (${cap(detail.replace(/\s+/g, " ").trim(), 180)})` : ""
  return new Error(`no debuggable WebView in ${appId} — enable a debug build (WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)) and open the editor or terminal${why}`)
}

/** `/json` entries, malformed rows dropped, no size surprises. */
export function parseTargets(value: unknown): CdpTarget[] {
  if (!Array.isArray(value)) return []
  const targets: CdpTarget[] = []
  for (const item of value) {
    if (!item || typeof item !== "object" || Array.isArray(item)) continue
    const o = item as Record<string, unknown>
    const id = String(o.id ?? "")
    const type = String(o.type ?? "")
    const url = String(o.url ?? "")
    if (!id || !type || !url) continue
    const ws = typeof o.webSocketDebuggerUrl === "string" && o.webSocketDebuggerUrl ? o.webSocketDebuggerUrl : null
    targets.push({ id, type, title: String(o.title ?? ""), url, wsUrl: ws })
  }
  return targets
}

export function pageTargets(targets: CdpTarget[]): CdpTarget[] {
  return targets.filter((t) => t.type === "page" && t.wsUrl)
}

export function targetLines(targets: CdpTarget[]): string {
  if (!targets.length) return "(no page targets)"
  return targets.map((t) => `- ${cap(t.label || t.title || "(untitled)", 120)} [${t.type}] ${cap(t.url, 400)}`).join("\n")
}

/** One target per call: a url (or enriched label) substring when several pages are open, never a guess. */
export function pickTarget(targets: CdpTarget[], url?: string | null): CdpTarget {
  const pages = pageTargets(targets)
  if (!pages.length) throw noWebViewError("the app")
  const wanted = String(url ?? "").trim()
  if (!wanted) {
    if (pages.length === 1) return pages[0]
    throw new Error(`${pages.length} WebView targets are open — pass url (a substring) to pick one:\n${targetLines(pages)}`)
  }
  const needle = wanted.toLowerCase()
  const matches = pages.filter((t) => t.url.toLowerCase().includes(needle) || (t.label ?? "").toLowerCase().includes(needle))
  if (matches.length === 1) return matches[0]
  if (!matches.length) throw new Error(`no WebView target matches "${cap(wanted, 120)}" — open targets:\n${targetLines(pages)}`)
  throw new Error(`${matches.length} WebView targets match "${cap(wanted, 120)}" — pass a longer url:\n${targetLines(matches)}`)
}

/** `pidof <appId>`: one pid, or an error that asks for the explicit override when several match. */
export function parsePid(output: unknown): number {
  const nums = String(output ?? "").trim().split(/\s+/).filter((s) => /^\d+$/.test(s)).map(Number).filter((n) => n > 0)
  if (!nums.length) throw new Error("no app pid — start the app (debug build) or pass pid")
  if (nums.length > 1) throw new Error(`several pids match (${nums.join(", ")}) — pass pid`)
  return nums[0]
}

/** `adb forward tcp:0 …` prints the assigned port. */
export function parseForwardPort(output: unknown): number {
  const text = String(output ?? "").trim()
  const m = /(?:^|\s)(\d{2,5})\s*$/.exec(text)
  const port = Number(m?.[1] ?? 0)
  if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error(`adb forward didn't report a port (${cap(text, 120) || "empty output"})`)
  return port
}

/** Runtime.evaluate's reply → display text; exceptionDetails stays structured, no throw. */
export function shapeEvalResult(result: any): EvalOutcome {
  const details = result?.exceptionDetails
  if (details) {
    const description = details.exception?.description ?? details.text ?? "exception"
    const line = Number(details.lineNumber)
    const column = Number(details.columnNumber)
    const where = Number.isFinite(line) && Number.isFinite(column) ? ` (line ${line + 1}, column ${column + 1})` : ""
    return { text: cap(`Exception${where}: ${String(description)}`, MAX_OUT), isException: true }
  }
  const remote = result?.result ?? {}
  let value: string
  if (remote.unserializableValue != null) value = String(remote.unserializableValue)
  else if (remote.type === "undefined") value = "undefined"
  else if (remote.value !== undefined) value = typeof remote.value === "string" ? remote.value : JSON.stringify(remote.value)
  else value = String(remote.description ?? "(no value)")
  return { text: cap(value, MAX_OUT), isException: false }
}

function parseJson(text: string, what: string): unknown {
  try {
    return JSON.parse(text)
  } catch {
    throw new Error(`${what} did not answer JSON (${cap(text.replace(/\s+/g, " ").trim(), 120) || "empty"})`)
  }
}

async function readTargets(port: number, timeoutMs: number): Promise<CdpTarget[]> {
  const res = await fetch(`http://127.0.0.1:${port}/json`, {
    headers: { accept: "application/json" },
    redirect: "error",
    signal: AbortSignal.timeout(timeoutMs),
  })
  if (!res.ok) throw new Error(`GET /json answered ${res.status}`)
  const declared = Number(res.headers.get("content-length") ?? 0)
  if (declared > MAX_JSON) throw new Error(`GET /json is too large (${declared} bytes)`)
  const text = await res.text()
  if (text.length > MAX_JSON) throw new Error(`GET /json is too large (${text.length} chars)`)
  return parseTargets(parseJson(text, "GET /json"))
}

/** Opens the forward + `/json`. Always `close()` the session in a finally. */
export async function openWebViewSession(tool: string, serial: string, appId: string, pidOverride?: number | null): Promise<WebViewSession> {
  let pid: number
  if (pidOverride != null) {
    pid = parsePid(String(pidOverride))
  } else {
    const out = await adbText(tool, serial, ["shell", "pidof", appId], { timeoutMs: 8000 }).catch(() => "")
    if (!out.trim()) throw noWebViewError(appId, "pidof is empty — is the app running?")
    pid = parsePid(out)
  }

  let port: number
  try {
    port = parseForwardPort(await adbText(tool, serial, ["forward", "tcp:0", `localabstract:webview_devtools_remote_${pid}`], { timeoutMs: 8000 }))
  } catch (e: any) {
    throw noWebViewError(appId, String(e?.message ?? e))
  }

  let closed = false
  const close = async () => {
    if (closed) return
    closed = true
    await adbText(tool, serial, ["forward", "--remove", `tcp:${port}`], { timeoutMs: 8000 }).catch(() => "")
  }
  try {
    return { pid, port, targets: await readTargets(port, 8000), close }
  } catch (e: any) {
    await close()
    throw noWebViewError(appId, String(e?.message ?? e))
  }
}

interface Pending { resolve: (value: any) => void; reject: (error: Error) => void; timer: NodeJS.Timeout }

const IDENTIFY = `(() => ({ title: document.title, href: location.href, cm: !!document.querySelector(".cm-content"), term: !!document.querySelector("#term") }))()`

/** A `loadDataWithBaseURL` page reports about:blank, so identify it from its DOM instead of its URL. */
export async function identifyTarget(target: CdpTarget, timeoutMs = 4000): Promise<CdpTarget> {
  if (!target.wsUrl) return target
  try {
    const outcome = await evaluateExpression(target.wsUrl, IDENTIFY, { awaitPromise: false, timeoutMs })
    if (outcome.isException) return target
    const info = JSON.parse(outcome.text) as { title?: unknown; href?: unknown; cm?: unknown; term?: unknown }
    const kind = info.cm ? "CodeMirror editor" : info.term ? "xterm terminal" : ""
    const title = typeof info.title === "string" ? info.title.trim() : ""
    const href = typeof info.href === "string" && info.href && info.href !== "about:blank" ? info.href : ""
    const label = [kind, title].filter(Boolean).join(" · ")
    return { ...target, ...(href ? { url: href } : {}), ...(label ? { label } : {}) }
  } catch {
    return target
  }
}

/** Sequential target listing is cheap, but cap the fingerprint evaluations so a WebView farm can't stall it. */
export async function enrichTargets(targets: CdpTarget[], timeoutMs = 4000): Promise<CdpTarget[]> {
  const pages = pageTargets(targets).slice(0, 8)
  const enriched = new Map<string, CdpTarget>()
  await Promise.all(pages.map(async (page) => { enriched.set(page.id, await identifyTarget(page, timeoutMs)) }))
  return targets.map((t) => enriched.get(t.id) ?? t)
}

/** Runtime.enable, then Runtime.evaluate (returnByValue, optional awaitPromise), capped. */
export async function evaluateExpression(wsUrl: string, expression: string, opts: { awaitPromise?: boolean; timeoutMs?: number } = {}): Promise<EvalOutcome> {
  const timeoutMs = Math.min(60_000, Math.max(1000, Math.round(opts.timeoutMs ?? 15_000)))
  const ws = new WebSocket(wsUrl, { handshakeTimeout: Math.min(timeoutMs, CONNECT_MS), maxPayload: MAX_JSON })
  const pending = new Map<number, Pending>()
  const failAll = (error: Error) => {
    for (const [id, p] of pending) {
      clearTimeout(p.timer)
      pending.delete(id)
      p.reject(error)
    }
  }
  ws.on("message", (raw: any) => {
    let message: any
    try {
      message = JSON.parse(String(raw))
    } catch {
      return
    }
    if (typeof message.id !== "number") return
    const p = pending.get(message.id)
    if (!p) return
    pending.delete(message.id)
    clearTimeout(p.timer)
    if (message.error) p.reject(new Error(`CDP ${message.error.code ?? "error"}: ${message.error.message ?? "request failed"}`))
    else p.resolve(message.result)
  })
  ws.on("error", (e: Error) => failAll(new Error(`CDP socket error: ${cap(e.message, 200)}`)))
  ws.on("close", () => failAll(new Error("CDP socket closed before answering")))

  try {
    await new Promise<void>((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error(`CDP connect timed out after ${Math.min(timeoutMs, CONNECT_MS)} ms`)), Math.min(timeoutMs, CONNECT_MS))
      ws.once("open", () => {
        clearTimeout(timer)
        resolve()
      })
      ws.once("error", (e: Error) => {
        clearTimeout(timer)
        reject(new Error(`CDP connect failed: ${cap(e.message, 200)}`))
      })
    })

    const call = (id: number, method: string, params: Record<string, unknown>) => new Promise<any>((resolve, reject) => {
      const timer = setTimeout(() => {
        pending.delete(id)
        reject(new Error(`${method}: no reply from the WebView within ${timeoutMs} ms`))
      }, timeoutMs)
      pending.set(id, { resolve, reject, timer })
      ws.send(JSON.stringify({ id, method, params }), (error?: Error) => {
        if (!error) return
        pending.delete(id)
        clearTimeout(timer)
        reject(new Error(`CDP send failed: ${cap(error.message, 200)}`))
      })
    })

    await call(1, "Runtime.enable", {})
    const result = await call(2, "Runtime.evaluate", {
      expression,
      returnByValue: true,
      awaitPromise: opts.awaitPromise !== false,
      userGesture: true,
      timeout: Math.max(1000, timeoutMs - 500),
    })
    return shapeEvalResult(result)
  } finally {
    try { ws.terminate() } catch { /* already gone */ }
  }
}
