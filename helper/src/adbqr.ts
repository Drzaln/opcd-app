// Android 11+ wireless debugging with a QR code (Android Studio's "Pair device with QR code").
//
// The phone app shows `WIFI:T:ADB;S:<name>;P:<password>;;`. The target phone scans it and advertises
// `_adb-tls-pairing._tcp` under <name>; we find that service, `adb pair` with the password, then make
// sure adb is connected (adb's auto-connect after pairing often doesn't happen, see below).
//
// adb's own mDNS client ("adb discovery") often sees nothing on macOS, e.g. when Tailscale's utun
// interfaces are up, while macOS mDNSResponder (`dns-sd`) sees the phone fine. So every lookup asks
// both `adb mdns services` and `dns-sd`.
import { execFile, spawn } from "node:child_process"
import { existsSync } from "node:fs"
import { randomInt } from "node:crypto"
import { findAdb, parseDevices } from "./adb.ts"

export const PAIRING_TYPE = "_adb-tls-pairing._tcp"
export const CONNECT_TYPE = "_adb-tls-connect._tcp"

/** No `;:,"\` (they'd break the WIFI: payload) and no look-alikes (0/o, 1/l). */
const ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789"
const token = (n: number) => Array.from({ length: n }, () => ALPHABET[randomInt(ALPHABET.length)]).join("")

export interface QrCredentials { name: string; password: string }

export function qrCredentials(): QrCredentials {
  return { name: `opencode-${token(8)}`, password: token(12) }
}

export function qrPayload(c: QrCredentials): string {
  return `WIFI:T:ADB;S:${c.name};P:${c.password};;`
}

export interface MdnsService { name: string; type: string; host: string; port: number }

export const serviceAddress = (s: { host: string; port: number }) => (s.host.includes(":") ? `[${s.host}]:${s.port}` : `${s.host}:${s.port}`)

// ── Parsing ─────────────────────────────────────────────────────────────────────────────────────

/** `adb mdns services`: "List of discovered mdns services" then `name\ttype\thost:port` lines. */
export function parseMdnsServices(text: string): MdnsService[] {
  const out: MdnsService[] = []
  for (const line of text.split(/\r?\n/)) {
    const f = line.trim().split(/[\t ]+/)
    if (f.length < 3 || !f[1].startsWith("_adb")) continue
    const colon = f[2].lastIndexOf(":")
    const port = Number(f[2].slice(colon + 1))
    if (colon < 1 || !Number.isInteger(port) || port < 1 || port > 65535) continue
    const host = f[2].slice(0, colon).replace(/^\[(.*)\]$/, "$1")
    out.push({ name: f[0], type: f[1].replace(/\.$/, ""), host, port })
  }
  return out
}

/** `dns-sd -B <type> local.` lines: ` 6:20:18.993  Add  2  15 local.  _adb-tls-pairing._tcp.  name`. */
export function parseBrowse(text: string, type: string): string[] {
  const names = new Set<string>()
  for (const line of text.split(/\r?\n/)) {
    const f = line.trim().split(/\s+/)
    const i = f.findIndex((x) => x.startsWith(type))
    if (i < 0 || !f.includes("Add") || i + 1 >= f.length) continue
    names.add(f.slice(i + 1).join(" ")) // instance names may contain spaces
  }
  return [...names]
}

/** `dns-sd -L`: `… can be reached at Android.local.:39299 (interface 15)`. */
export function parseResolve(text: string): { host: string; port: number } | null {
  const m = /can be reached at (\S+):(\d+)/.exec(text)
  if (!m) return null
  return { host: m[1].replace(/\.$/, ""), port: Number(m[2]) }
}

/** The first IPv4 address on an `Add` line of `dns-sd -G v4 <host>`. */
export function parseAddress(text: string): string | null {
  for (const line of text.split(/\r?\n/)) {
    if (!/\bAdd\b/.test(line)) continue
    for (const f of line.trim().split(/\s+/)) {
      const parts = f.split(".")
      if (parts.length === 4 && parts.every((p) => /^\d{1,3}$/.test(p) && Number(p) < 256)) return f
    }
  }
  return null
}

/** `adb pair` can exit 0 on failure, so the output decides. `[guid=adb-…]` names the device's mDNS services. */
export function parsePairOutput(text: string): { ok: boolean; guid: string | null } {
  return { ok: /Successfully paired/i.test(text), guid: /guid=([^\]\s]+)/.exec(text)?.[1] ?? null }
}

export function friendlyPairError(text: string, address: string): string {
  const t = text.toLowerCase()
  if (t.includes("wrong password")) return "The target phone rejected the password. Close its QR scanner and scan the new code."
  if (/protocol fault|connection refused|unable to connect|failed to connect/.test(t)) {
    return `Couldn't reach the target phone at ${address}. Keep its "Pair device with QR code" screen open and make sure it's on the same Wi-Fi as the Mac.`
  }
  return text.trim() || "Pairing failed"
}

// ── Lookup ──────────────────────────────────────────────────────────────────────────────────────

const dnsSdBin = () => process.env.OC_HELPER_DNSSD ?? "/usr/bin/dns-sd"

/** dns-sd never exits by itself: read its output for up to `ms` (or until `done` matches), then kill it. */
export function capture(bin: string, args: string[], ms: number, done: (out: string) => boolean = () => false, signal?: AbortSignal): Promise<string> {
  if (!existsSync(bin)) return Promise.resolve("")
  return new Promise((resolve) => {
    let out = ""
    let finished = false
    const proc = spawn(bin, args, { stdio: ["ignore", "pipe", "ignore"] })
    const finish = () => {
      if (finished) return
      finished = true
      clearTimeout(timer)
      signal?.removeEventListener("abort", finish)
      try { proc.kill("SIGKILL") } catch { /* gone */ }
      resolve(out)
    }
    const timer = setTimeout(finish, ms)
    signal?.addEventListener("abort", finish)
    proc.stdout!.on("data", (c: Buffer) => { out += c.toString("utf8"); if (out.length > 256 * 1024 || done(out)) finish() })
    proc.on("error", finish)
    proc.on("exit", finish)
  })
}

function run(bin: string, args: string[], timeoutMs: number): Promise<string> {
  return new Promise((resolve) => {
    execFile(bin, args, { timeout: timeoutMs, maxBuffer: 4 * 1024 * 1024 }, (_err, stdout, stderr) => resolve(`${stdout ?? ""}${stderr ?? ""}`))
  })
}

/** Resolves one Bonjour instance to host:port, the host to IPv4 when it has one. */
async function bonjourResolve(name: string, type: string, signal?: AbortSignal): Promise<MdnsService | null> {
  const bin = dnsSdBin()
  const target = parseResolve(await capture(bin, ["-L", name, type, "local."], 3000, (o) => parseResolve(o) != null, signal))
  if (!target) return null
  const ip = parseAddress(await capture(bin, ["-G", "v4", target.host], 3000, (o) => parseAddress(o) != null, signal))
  return { name, type, host: ip ?? target.host, port: target.port }
}

/**
 * Services of `type` from adb and from macOS Bonjour, merged by name. `want` narrows which Bonjour
 * instances get resolved (each resolve is a couple of dns-sd runs).
 */
export async function findServices(type: string, want: (name: string) => boolean = () => true, signal?: AbortSignal): Promise<MdnsService[]> {
  const adb = findAdb()
  const fromAdb = adb ? run(adb, ["mdns", "services"], 10_000).then(parseMdnsServices) : Promise.resolve([] as MdnsService[])
  const browse = capture(dnsSdBin(), ["-B", type, "local."], 1500, () => false, signal).then((o) => parseBrowse(o, type))
  const merged = (await fromAdb).filter((s) => s.type.startsWith(type) && want(s.name))
  const names = (await browse).filter((n) => want(n) && !merged.some((s) => s.name === n))
  const resolved = await Promise.all(names.map((n) => bonjourResolve(n, type, signal)))
  for (const s of resolved) if (s) merged.push(s)
  return merged
}

// ── The QR flow ─────────────────────────────────────────────────────────────────────────────────

export type QrState = "waiting" | "pairing" | "connecting" | "connected" | "failed" | "cancelled"
export interface QrProgress { state: QrState; address?: string; serial?: string; message?: string }

const HOSTNAME = /^[A-Za-z0-9.\-:]{1,255}$/
const sleep = (ms: number, signal?: AbortSignal) => new Promise<void>((r) => {
  const t = setTimeout(done, ms)
  function done() { clearTimeout(t); signal?.removeEventListener("abort", done); r() }
  signal?.addEventListener("abort", done)
})

export const NO_SCAN_MESSAGE = "No phone answered the QR code. QR pairing needs the target phone and the Mac on the same Wi-Fi " +
  "(Tailscale alone isn't enough), on a network that allows device discovery. Otherwise use the Pairing code tab."

/**
 * Waits (up to `timeoutMs`) for the target phone to advertise our service name, pairs with the
 * password, then waits for the device in `adb devices` (connecting by hand when adb doesn't).
 */
export async function qrPair(c: QrCredentials, progress: (p: QrProgress) => void, signal: AbortSignal, timeoutMs = 120_000): Promise<string> {
  const adb = findAdb()
  if (!adb) throw new Error("adb not found — install Android platform-tools on the Mac")
  const deadline = Date.now() + timeoutMs
  let service: MdnsService | undefined
  while (!service) {
    if (signal.aborted) throw new Error("Cancelled")
    service = (await findServices(PAIRING_TYPE, (n) => n === c.name, signal)).find((s) => s.name === c.name && HOSTNAME.test(s.host))
    if (service) break
    if (Date.now() > deadline) throw new Error(NO_SCAN_MESSAGE)
    await sleep(500, signal)
  }
  const address = serviceAddress(service)
  progress({ state: "pairing", address })
  const out = (await run(adb, ["pair", address, c.password], 45_000)).trim()
  const { ok, guid } = parsePairOutput(out)
  if (!ok) throw new Error(friendlyPairError(out, address))
  if (signal.aborted) throw new Error("Cancelled")
  progress({ state: "connecting", address })
  return waitForConnection(adb, service.host, guid, signal)
}

/** The serial in `adb devices -l` that belongs to this host or guid, if it's ready. */
export function matchDevice(devicesText: string, hosts: Set<string>, guid: string | null): string | null {
  for (const d of parseDevices(devicesText)) {
    if (d.state !== "device") continue
    if (guid && d.serial.startsWith(guid)) return d.serial
    for (const h of hosts) if (d.serial.startsWith(`${h}:`) || d.serial.startsWith(`[${h}]:`)) return d.serial
  }
  return null
}

async function waitForConnection(adb: string, host: string, guid: string | null, signal: AbortSignal, timeoutMs = 30_000): Promise<string> {
  const deadline = Date.now() + timeoutMs
  const hosts = new Set([host])
  let triedConnect = false
  while (Date.now() < deadline) {
    if (signal.aborted) throw new Error("Cancelled")
    const serial = matchDevice(await run(adb, ["devices", "-l"], 15_000), hosts, guid)
    if (serial) return serial
    // adb's auto-connect after pairing relies on its own mDNS, which may see nothing.
    if (!triedConnect) {
      const svc = (await findServices(CONNECT_TYPE, () => true, signal)).find((s) => (guid != null && s.name === guid) || s.host === host)
      if (svc && HOSTNAME.test(svc.host)) {
        triedConnect = true
        hosts.add(svc.host)
        await run(adb, ["connect", serviceAddress(svc)], 20_000)
        continue
      }
    }
    await sleep(1000, signal)
  }
  throw new Error("Paired, but the phone didn't connect. Keep Wireless debugging on: it usually appears within a minute, " +
    "or connect it with its IP & port from the Wireless debugging screen.")
}
