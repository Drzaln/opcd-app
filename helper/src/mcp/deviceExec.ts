// Bounded adb/simctl runner for the MCP server: every call has a timeout, a maxBuffer and a kill, and
// every failure names the tool, the serial and the command — an agent can act on that, "adb failed"
// it can't.
import { spawn } from "node:child_process"
import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs"
import { tmpdir } from "node:os"
import { join } from "node:path"
import { checkSerial, findAdb } from "../adb.ts"
import { findXcrun, isSimulator } from "../sim.ts"
import { extractUiXml } from "./selector.ts"

export interface ExecOptions {
  tool: string
  serial?: string | null
  timeoutMs?: number
  maxBytes?: number
  env?: NodeJS.ProcessEnv
}

export interface ExecResult { stdout: Buffer; code: number | null; timedOut: boolean; truncated: boolean }

const DEFAULT_TIMEOUT = 10_000
const DEFAULT_MAX_BYTES = 4 * 1024 * 1024

function failure(opts: ExecOptions, bin: string, args: string[], detail: string): Error {
  const command = [bin, ...args].join(" ")
  const where = opts.serial ? `${opts.tool} ${opts.serial}` : opts.tool
  return new Error(`${where}: \`${command}\` ${detail}`)
}

/** One command, bounded in time and output. Non-zero exits resolve (callers parse) unless there is no output at all. */
export function runBounded(bin: string, args: string[], opts: ExecOptions): Promise<ExecResult> {
  const timeoutMs = opts.timeoutMs ?? DEFAULT_TIMEOUT
  const maxBytes = opts.maxBytes ?? DEFAULT_MAX_BYTES
  return new Promise((resolve, reject) => {
    const proc = spawn(bin, args, { stdio: ["ignore", "pipe", "pipe"], env: opts.env })
    const out: Buffer[] = []
    const err: Buffer[] = []
    let outBytes = 0
    let errBytes = 0
    let timedOut = false
    let truncated = false
    let done = false
    const timer = setTimeout(() => {
      timedOut = true
      try { proc.kill("SIGKILL") } catch { /* already gone */ }
    }, timeoutMs)
    const collect = (chunks: Buffer[], chunk: Buffer, stderr: boolean) => {
      const limit = stderr ? 128 * 1024 : maxBytes
      const used = stderr ? errBytes : outBytes
      if (used >= limit) {
        if (!stderr) { truncated = true; try { proc.kill("SIGKILL") } catch { /* gone */ } }
        return
      }
      const room = limit - used
      const slice = chunk.length > room ? chunk.subarray(0, room) : chunk
      chunks.push(slice)
      if (stderr) errBytes += slice.length
      else outBytes += slice.length
      if (!stderr && chunk.length > room) {
        truncated = true
        try { proc.kill("SIGKILL") } catch { /* gone */ }
      }
    }
    proc.stdout!.on("data", (c: Buffer) => collect(out, c, false))
    proc.stderr!.on("data", (c: Buffer) => collect(err, c, true))
    proc.on("error", (e: NodeJS.ErrnoException) => {
      clearTimeout(timer)
      if (done) return
      done = true
      reject(failure(opts, bin, args, e.code === "ENOENT" ? `isn't installed (${bin} not found)` : `couldn't start: ${e.message}`))
    })
    proc.on("close", (code) => {
      clearTimeout(timer)
      if (done) return
      done = true
      const stdout = Buffer.concat(out)
      const stderr = Buffer.concat(err).toString("utf8").trim()
      if (timedOut) return reject(failure(opts, bin, args, `timed out after ${timeoutMs} ms${stderr ? `: ${clip(stderr, 300)}` : ""}`))
      if (code !== 0 && !stdout.length && stderr) return reject(failure(opts, bin, args, `failed (exit ${code}): ${clip(stderr, 300)}`))
      resolve({ stdout, code, timedOut, truncated })
    })
  })
}

function clip(text: string, max: number): string {
  const one = text.replace(/\s+/g, " ").trim()
  return one.length > max ? `${one.slice(0, max)}…` : one
}

export function requireAdb(tool: string, serial: string): string {
  const bin = findAdb()
  if (!bin) throw new Error(`${tool}: adb not found — install Android platform-tools on the Mac (or set OC_HELPER_ADB)`)
  return bin
}

export function requireSimctl(tool: string): string {
  const bin = findXcrun()
  if (!bin) throw new Error(`${tool}: Xcode's simctl isn't available on the Mac (install Xcode, or point OC_HELPER_XCRUN at xcrun)`)
  return bin
}

export function requireAndroid(tool: string, serial: string): string {
  if (isSimulator(serial)) throw new Error(`${tool}: not supported on iOS simulator (this is an Android-only API)`)
  return requireAdb(tool, serial)
}

export const isSim = (serial: string) => isSimulator(serial)

export function safeSerial(tool: string, serial: string): string {
  try {
    return checkSerial(serial)
  } catch {
    throw new Error(`${tool}: pick a device serial (see devices) — "${serial}" isn't one`)
  }
}

/** `adb -s <serial> …`, bounded. */
export async function adb(tool: string, serial: string, args: string[], opts: Partial<ExecOptions> = {}): Promise<ExecResult> {
  const bin = requireAdb(tool, serial)
  return runBounded(bin, ["-s", safeSerial(tool, serial), ...args], { tool, serial, ...opts })
}

export async function adbText(tool: string, serial: string, args: string[], opts: Partial<ExecOptions> = {}): Promise<string> {
  return (await adb(tool, serial, args, opts)).stdout.toString("utf8").trim()
}

export async function adbShell(tool: string, serial: string, args: string[], opts: Partial<ExecOptions> = {}): Promise<string> {
  return adbText(tool, serial, ["shell", ...args], opts)
}

/** `xcrun simctl …`, bounded. */
export async function simctl(tool: string, udid: string, args: string[], opts: Partial<ExecOptions> = {}): Promise<string> {
  const bin = requireSimctl(tool)
  return (await runBounded(bin, ["simctl", ...args], { tool, serial: udid, ...opts })).stdout.toString("utf8").trim()
}

// ── Screenshots ────────────────────────────────────────────────────────────────────────────────

export function pngSize(png: Buffer): { width: number; height: number } | null {
  if (png.length < 24 || png[0] !== 0x89 || png.toString("ascii", 1, 4) !== "PNG") return null
  return { width: png.readUInt32BE(16), height: png.readUInt32BE(20) }
}

const SIPS = "/usr/bin/sips"

/** `sips` is part of macOS; when it's missing the full-size PNG is returned with a note instead. */
export async function downscalePng(png: Buffer, maxWidth: number, tool: string, serial: string | null): Promise<{ png: Buffer; note: string | null }> {
  const size = pngSize(png)
  if (!size) return { png, note: "not downscaled (not a PNG)" }
  if (size.width <= maxWidth) return { png, note: null }
  if (!existsSync(SIPS)) return { png, note: `not downscaled: ${SIPS} missing (${size.width}px wide)` }
  const dir = mkdtempSync(join(tmpdir(), "oc-mcp-shot-"))
  try {
    const src = join(dir, "in.png")
    const out = join(dir, "out.png")
    writeFileSync(src, png)
    await runBounded(SIPS, ["--resampleWidth", String(maxWidth), "-s", "format", "png", src, "--out", out], { tool: `${tool}:sips`, serial, timeoutMs: 10_000, maxBytes: 256 * 1024 })
    const small = readFileSync(out)
    const dims = pngSize(small)
    return { png: small, note: `${size.width}→${dims?.width ?? maxWidth}px` }
  } catch (e: any) {
    return { png, note: `not downscaled: ${clip(String(e?.message ?? e), 160)}` }
  } finally {
    rmSync(dir, { recursive: true, force: true })
  }
}

export async function screenshotPng(tool: string, serial: string, maxWidth = 720): Promise<{ png: Buffer; width: number; height: number; note: string | null }> {
  const width = Math.round(Math.min(2400, Math.max(200, maxWidth)))
  let raw: Buffer
  if (isSimulator(serial)) {
    const xcrun = requireSimctl(tool)
    const dir = mkdtempSync(join(tmpdir(), "oc-mcp-simshot-"))
    try {
      const file = join(dir, "shot.png")
      await runBounded(xcrun, ["simctl", "io", serial, "screenshot", "--type=png", file], { tool, serial, timeoutMs: 20_000, maxBytes: 256 * 1024 })
      raw = readFileSync(file)
    } finally {
      rmSync(dir, { recursive: true, force: true })
    }
  } else {
    raw = (await adb(tool, serial, ["exec-out", "screencap", "-p"], { timeoutMs: 20_000, maxBytes: 32 * 1024 * 1024 })).stdout
  }
  if (!raw.length) throw new Error(`${tool} ${serial}: the screenshot came back empty`)
  const scaled = await downscalePng(raw, width, tool, serial)
  const dims = pngSize(scaled.png) ?? { width: 0, height: 0 }
  return { png: scaled.png, ...dims, note: scaled.note }
}

// ── UI dump + display metrics ──────────────────────────────────────────────────────────────────

/** Raw uiautomator XML. `exec-out … /dev/tty` is one round trip; the file fallback covers devices that refuse it. */
export async function dumpUiXml(tool: string, serial: string): Promise<string> {
  const direct = await adbText(tool, serial, ["exec-out", "uiautomator", "dump", "/dev/tty"], { timeoutMs: 25_000, maxBytes: 8 * 1024 * 1024 })
  const xml = extractUiXml(direct)
  if (xml) return xml
  const path = "/sdcard/oc-mcp-window.xml"
  const dumped = await adbShell(tool, serial, ["uiautomator", "dump", path], { timeoutMs: 25_000 })
  const read = await adbText(tool, serial, ["exec-out", "cat", path], { timeoutMs: 15_000, maxBytes: 8 * 1024 * 1024 })
  await adbShell(tool, serial, ["rm", "-f", path]).catch(() => "")
  const fromFile = extractUiXml(read)
  if (fromFile) return fromFile
  throw new Error(`${tool} ${serial}: uiautomator dump produced no XML${dumped ? ` (${clip(dumped, 200)})` : ""}`)
}

export async function waitForBoot(serial: string, timeoutMs: number, tool = "wait_for_boot"): Promise<boolean> {
  const until = Date.now() + timeoutMs
  while (Date.now() < until) {
    try {
      const booted = (await adbShell(tool, serial, ["getprop", "sys.boot_completed"], { timeoutMs: 5000 })).trim()
      if (booted === "1") return true
    } catch { /* device not up yet */ }
    await new Promise((r) => setTimeout(r, 2000))
  }
  return false
}
