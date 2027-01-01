// Beads issue tracking for the phone: one thin wrapper over the `bd` CLI in the project folder.
// Every call spawns with an argument array (never a shell) and validates fallible inputs here.
import { spawn } from "node:child_process"
import { statSync } from "node:fs"
import { join } from "node:path"

const MAX_OUT = 16 * 1024 * 1024
const TIMEOUT_MS = 25_000
const STATUSES = new Set(["open", "in_progress", "blocked", "deferred", "closed"])
const TYPES = new Set(["task", "bug", "feature", "chore", "epic", "decision", "spike", "story", "milestone"])
const ID_RE = /^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/

export interface BeadsListResult {
  issues: unknown[]
  blockedBy: Record<string, string[]>
  fetchedAt: number
}

interface BdResult {
  out: string
}

function checkBeadsRoot(root: string): void {
  const st = statSync(join(root, ".beads"), { throwIfNoEntry: false })
  if (!st?.isDirectory()) throw new Error("No .beads folder in this project")
}

function cleanError(text: string): string {
  const lines = text.replace(/\r/g, "").split("\n").map((l) => l.trimEnd()).filter(Boolean)
  const joined = lines.join("\n")
  return joined.length > 900 ? `${joined.slice(0, 900)}…` : joined
}

function runBd(root: string, args: string[]): Promise<BdResult> {
  return new Promise((resolve, reject) => {
    let child: ReturnType<typeof spawn>
    try {
      child = spawn("bd", args, { cwd: root, stdio: ["ignore", "pipe", "pipe"] })
    } catch {
      reject(new Error("bd CLI not found on the Mac — install Beads and make sure `bd` is on PATH"))
      return
    }
    let out = ""
    let err = ""
    let oversized = false
    let timedOut = false
    let settled = false
    const settle = (fn: () => void) => {
      if (settled) return
      settled = true
      clearTimeout(timer)
      fn()
    }
    const timer = setTimeout(() => {
      timedOut = true
      try { child.kill("SIGTERM") } catch { /* already gone */ }
    }, TIMEOUT_MS)
    child.stdout?.on("data", (chunk: Buffer) => {
      if (out.length + chunk.length > MAX_OUT) { oversized = true; try { child.kill("SIGTERM") } catch { /* */ } ; return }
      out += chunk.toString("utf8")
    })
    child.stderr?.on("data", (chunk: Buffer) => {
      if (err.length < 32_000) err += chunk.toString("utf8")
    })
    child.on("error", (e: NodeJS.ErrnoException) => {
      settle(() => reject(new Error(
        e.code === "ENOENT"
          ? "bd CLI not found on the Mac — install Beads and make sure `bd` is on PATH"
          : String(e.message || e),
      )))
    })
    child.on("close", (code) => {
      settle(() => {
        if (timedOut) return reject(new Error("bd timed out after 25s"))
        if (oversized) return reject(new Error("bd output was too large"))
        if (code !== 0) return reject(new Error(cleanError(err || out) || `bd exited with code ${code}`))
        resolve({ out })
      })
    })
  })
}

function parseArray(out: string, label: string): unknown[] {
  let parsed: unknown
  try { parsed = JSON.parse(out.trim() || "[]") } catch { throw new Error(`${label} returned invalid JSON`) }
  if (!Array.isArray(parsed)) throw new Error(`${label} returned an unexpected shape`)
  return parsed
}

function checkId(value: unknown): string {
  const id = String(value ?? "").trim()
  if (!ID_RE.test(id)) throw new Error("Invalid ticket id")
  return id
}

function checkStatus(value: unknown): string {
  const status = String(value ?? "").trim()
  if (!STATUSES.has(status)) throw new Error("Unknown ticket status")
  return status
}

export async function beadsList(root: string): Promise<BeadsListResult> {
  checkBeadsRoot(root)
  const [listOut, blockedOut] = await Promise.all([
    runBd(root, ["list", "--json", "--all", "--limit", "0"]),
    runBd(root, ["blocked", "--json"]),
  ])
  const issues = parseArray(listOut.out, "bd list")
  const blocked = parseArray(blockedOut.out, "bd blocked")
  const blockedBy: Record<string, string[]> = {}
  for (const row of blocked) {
    const obj = row && typeof row === "object" ? row as Record<string, unknown> : null
    const id = String(obj?.id ?? "")
    const blockers = Array.isArray(obj?.blocked_by) ? (obj.blocked_by as unknown[]).map(String) : []
    if (id && blockers.length) blockedBy[id] = blockers
  }
  return { issues, blockedBy, fetchedAt: Date.now() }
}

export interface BeadsShowResult {
  issue: unknown
  comments: unknown[]
  commentsError?: string
}

export async function beadsShow(root: string, params: Record<string, unknown>): Promise<BeadsShowResult> {
  checkBeadsRoot(root)
  const id = checkId(params.id)
  const { out } = await runBd(root, ["show", id, "--json"])
  let parsed: unknown
  try { parsed = JSON.parse(out.trim() || "null") } catch { throw new Error("bd show returned invalid JSON") }
  const issue = Array.isArray(parsed) ? parsed[0] : parsed
  if (!issue || typeof issue !== "object") throw new Error("Ticket not found")
  let comments: unknown[] = []
  let commentsError: string | undefined
  try {
    const { out: commentsOut } = await runBd(root, ["comments", id, "--json"])
    const parsedComments = JSON.parse(commentsOut.trim() || "[]")
    comments = Array.isArray(parsedComments) ? parsedComments : []
  } catch (e: any) {
    // A ticket is still useful when comments are unavailable (older bd, comment read failure).
    commentsError = cleanError(String(e?.message ?? e))
  }
  return commentsError ? { issue, comments, commentsError } : { issue, comments }
}

export async function beadsSetStatus(root: string, params: Record<string, unknown>): Promise<{ ok: true }> {
  checkBeadsRoot(root)
  const id = checkId(params.id)
  const status = checkStatus(params.status)
  const from = params.from == null || params.from === "" ? null : checkStatus(params.from)
  const args = ["update", id, "--status", status, "--json"]
  if (from) args.push("--if-status", from)
  await runBd(root, args)
  return { ok: true }
}

export async function beadsCreate(root: string, params: Record<string, unknown>): Promise<{ id: string }> {
  checkBeadsRoot(root)
  const title = String(params.title ?? "").trim()
  if (!title) throw new Error("Title is required")
  if (title.length > 200 || /[\r\n\0]/.test(title)) throw new Error("Invalid ticket title")
  const description = params.description == null ? "" : String(params.description)
  if (description.length > 8000 || description.includes("\0")) throw new Error("Ticket description is too long")
  const priority = params.priority == null || params.priority === "" ? 2 : Number(params.priority)
  if (!Number.isInteger(priority) || priority < 0 || priority > 4) throw new Error("Priority must be 0-4")
  const type = String(params.type ?? "task").trim()
  if (!TYPES.has(type)) throw new Error("Unknown ticket type")
  const args = ["create", "--json", "--title", title, "-p", String(priority), "-t", type]
  if (description.trim()) args.push("-d", description)
  const { out } = await runBd(root, args)
  let parsed: any
  try { parsed = JSON.parse(out.trim()) } catch { throw new Error("bd create returned invalid JSON") }
  const row = Array.isArray(parsed) ? parsed[0] : parsed
  const id = String(row?.id ?? "")
  return { id }
}
