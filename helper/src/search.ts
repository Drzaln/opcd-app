// Project-wide text search for the phone. Prefers ripgrep's JSON stream, then git grep, then grep;
// always spawns with an argument array (never a shell) and kills the child on token cancel.
import { spawn, type ChildProcess } from "node:child_process"

export interface SearchMatch {
  file: string
  line: number
  column?: number
  text: string
}

export interface SearchResponse {
  engine: "rg" | "git-grep" | "grep"
  matches: SearchMatch[]
  truncated: boolean
  files: number
}

const running = new Map<string, ChildProcess>()
// Cancels can arrive before the engine process is registered (or between fallbacks). Remember the
// token so the search stops as soon as it reaches a child instead of running to completion.
const cancelled = new Set<string>()
const MAX_FILES = 200
const MAX_LINE_CHARS = 500

/** Kill an in-flight search started with this token (query changed, screen left). */
export function cancelSearch(token: string | undefined): void {
  if (!token) return
  cancelled.add(token)
  const child = running.get(token)
  if (child) {
    child.kill("SIGTERM")
    running.delete(token)
  }
}

interface RunResult {
  out: string
  missing: boolean
  killed: boolean
  code: number | null
}

function run(cmd: string, args: string[], root: string, token: string | undefined, cap = 8 * 1024 * 1024): Promise<RunResult> {
  return new Promise((resolve) => {
    let child: ChildProcess
    try {
      child = spawn(cmd, args, { cwd: root, stdio: ["ignore", "pipe", "ignore"] })
    } catch {
      resolve({ out: "", missing: true, killed: false, code: null })
      return
    }
    if (token) running.set(token, child)
    let out = ""
    let killed = false
    let missing = false
    if (token && cancelled.has(token)) {
      killed = true
      child.kill("SIGTERM")
    }
    const timer = setTimeout(() => { killed = true; child.kill("SIGTERM") }, 15_000)
    child.stdout?.on("data", (chunk: Buffer) => {
      if (out.length < cap) out += chunk.toString("utf8")
      if (out.length >= cap) { killed = true; child.kill("SIGTERM") }
    })
    child.on("error", () => { missing = true; clearTimeout(timer) })
    child.on("close", (code, signal) => {
      clearTimeout(timer)
      // Killed by cancelSearch (or the timeout): the result is partial, not a clean "no matches".
      if (signal != null) killed = true
      if (token) { running.delete(token); cancelled.delete(token) }
      resolve({ out, missing, killed, code })
    })
  })
}

function bumpFile(files: Set<string>, file: string, state: { truncated: boolean }): boolean {
  if (files.has(file)) return true
  if (files.size >= MAX_FILES) { state.truncated = true; return false }
  files.add(file)
  return true
}

function clampText(text: string): string {
  return text.length > MAX_LINE_CHARS ? text.slice(0, MAX_LINE_CHARS) : text
}

async function withRg(root: string, query: string, glob: string | undefined, caseSensitive: boolean, maxResults: number, token?: string): Promise<SearchResponse | null> {
  const args = ["--json", "--no-messages", "--color", "never", "--line-number", "--column"]
  if (!caseSensitive) args.push("--ignore-case")
  if (glob) args.push("--glob", glob)
  args.push("-e", query)
  const result = await run("rg", args, root, token)
  if (result.missing) return null
  const files = new Set<string>()
  const matches: SearchMatch[] = []
  const state = { truncated: result.killed }
  for (const line of result.out.split("\n")) {
    if (matches.length >= maxResults) { state.truncated = true; break }
    if (!line.startsWith("{")) continue
    let parsed: any
    try { parsed = JSON.parse(line) } catch { continue }
    if (parsed.type !== "match") continue
    const file = String(parsed.data?.path?.text ?? "")
    const text = String(parsed.data?.lines?.text ?? "").replace(/\r?\n$/, "")
    if (!file || !bumpFile(files, file, state)) continue
    matches.push({
      file,
      line: Number(parsed.data?.line_number ?? 0),
      column: Number(parsed.data?.submatches?.[0]?.start ?? 0) + 1,
      text: clampText(text),
    })
  }
  return { engine: "rg", matches, truncated: state.truncated, files: files.size }
}

async function withGitGrep(root: string, query: string, glob: string | undefined, caseSensitive: boolean, maxResults: number, token?: string): Promise<SearchResponse | null> {
  const args = ["grep", "-n", "-I", "--no-color", "--full-name", "-F"]
  if (!caseSensitive) args.push("-i")
  args.push("-e", query)
  if (glob) args.push("--", glob)
  const result = await run("git", args, root, token)
  if (result.missing) return null
  // git grep exits 1 for "no matches"; 128/129 means not a repository or bad usage → grep fallback.
  if (result.code != null && result.code !== 0 && result.code !== 1) return null
  // 129 = usage error (not a repo) → let the grep fallback try.
  const files = new Set<string>()
  const matches: SearchMatch[] = []
  const state = { truncated: result.killed }
  for (const line of result.out.split("\n")) {
    if (matches.length >= maxResults) { state.truncated = true; break }
    const m = /^(.+?):(\d+):(.*)$/.exec(line)
    if (!m) continue
    if (!bumpFile(files, m[1], state)) continue
    matches.push({ file: m[1], line: Number(m[2]), text: clampText(m[3].replace(/\r?\n$/, "")) })
  }
  return { engine: "git-grep", matches, truncated: state.truncated, files: files.size }
}

async function withGrep(root: string, query: string, glob: string | undefined, caseSensitive: boolean, maxResults: number, token?: string): Promise<SearchResponse> {
  const args = ["-RIn", "-I", "--exclude-dir=.git", "--exclude-dir=node_modules", "--exclude-dir=build", "--exclude-dir=.gradle", "--exclude-dir=dist", "-F"]
  if (!caseSensitive) args.push("-i")
  if (glob) args.push(`--include=${glob}`)
  args.push("-e", query, ".")
  const result = await run("grep", args, root, token)
  const files = new Set<string>()
  const matches: SearchMatch[] = []
  const state = { truncated: result.killed }
  for (const line of result.out.split("\n")) {
    if (matches.length >= maxResults) { state.truncated = true; break }
    const m = /^\.?\/?(.+?):(\d+):(.*)$/.exec(line)
    if (!m) continue
    if (!bumpFile(files, m[1], state)) continue
    matches.push({ file: m[1], line: Number(m[2]), text: clampText(m[3].replace(/\r?\n$/, "")) })
  }
  return { engine: "grep", matches, truncated: state.truncated, files: files.size }
}

export async function contentSearch(
  root: string,
  query: string,
  options: { glob?: string; caseSensitive?: boolean; maxResults?: number; token?: string } = {},
): Promise<SearchResponse> {
  const q = String(query ?? "").trim()
  if (!q) throw new Error("Empty search")
  if (q.length > 500) throw new Error("Search text is too long")
  const glob = String(options.glob ?? "").trim() || undefined
  if (glob && (glob.length > 200 || glob.includes("\0"))) throw new Error("Invalid glob")
  const maxResults = Math.max(1, Math.min(1000, Number(options.maxResults) || 500))
  const caseSensitive = options.caseSensitive === true
  return (
    (await withRg(root, q, glob, caseSensitive, maxResults, options.token)) ??
    (await withGitGrep(root, q, glob, caseSensitive, maxResults, options.token)) ??
    (await withGrep(root, q, glob, caseSensitive, maxResults, options.token))
  )
}
