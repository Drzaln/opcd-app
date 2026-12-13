// Deterministic opencode 1.x API mock for app/device smoke tests.
//
//   node dist/mock.mjs --port 4199 --password secret [--host 0.0.0.0]
//
// One project at /mock/project, two sessions, canned messages (text, reasoning, tool, images), a
// two-file diff and an SSE /event stream that plays a fixed assistant reply after a prompt.
// Everything is in memory: the mock writes nothing to disk. Basic auth is `opencode` / the
// --password value; request bodies, expressions and auth values are never logged.
import { timingSafeEqual } from "node:crypto"
import { createServer, type IncomingMessage, type Server, type ServerResponse } from "node:http"
import { pathToFileURL } from "node:url"

export interface MockOptions { port?: number; host?: string; password: string }
export interface MockHandle { server: Server; port: number; host: string; close(): Promise<void> }

const DIR = "/mock/project"
const T0 = 1_700_000_000_000
const USER = "opencode"
const MAX_BODY = 64 * 1024
const MAX_TEXT = 4000
const MAX_MESSAGES = 100

// 64×64 patterned PNGs (checkerboard + diagonal): the app decodes and paints them, a device check
// can tell an image from a tree node, and pinch/zoom shows up in screenshots. Inline keeps the
// fixture deterministic and disk-free.
const TOOL_PNG = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAABMUlEQVR42u2aywnDMBAFp5JUkWMOKStlpoAUkQ4cHDA4IiCEfrurd9BFOowwyLt6Gi6P27aP1/36Hdv7+TOO+V7rs/nsk+dNjN7AbD7HwrGJGR9gJp/z4r9NjPoAs/hYO5Oj+Vg7k6P5WDuTo/lYO5Oj+Viv0735WK/TvflYr9O9+Viv0735eOvdW/Px1ru35uOtd2/Nx1vv3pqP9/t8LR/v9/laPt7v87V8vN/na/lEy/hK+UTL+Er5RMv4SvlEy/hK+UTP/XN8ouf+OT7Rc/8cn+i5f47Pam+BKZ/V3gJTPqu9BaZ8VnsLTPnID5AfID9AfoD8APkB8gPkB8gPkB8gP0B+gPwA+QHyA+QHyA+QHyA/QH6A/AD5AfID5AfID5AfID9AfoD8APkB8gPC/xM+qFm+4kwQfYsAAAAASUVORK5CYII"
const USER_PNG = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAABL0lEQVR42u2aOwrDMBAF5xA+Rc6aI+YAqdOmSHDA4AiDEPrtrl6hRipGGORdPQ3btn32cbs/fuP5ev+NY77X+mw+++R5E6M3MJvPsXBsYsYHmMnnvHi1iVEfYBYfa2dyNB9rZ3I0H2tncjQfa2dyNB/rdbo3H+t1ujcf63W6Nx/rdbo3H2+9e2s+3nr31ny89e6t+Xjr3Vvz8X6fr+Xj/T5fy8f7fb6Wj/f7fC2faBlfKZ9oGV8pn2gZXymfaBlfKZ/ouX+OT/TcP8cneu6f4xM998/xWe0tMOWz2ltgyme1t8CUz2pvgSkf+QHyA+QHyA+QHyA/QH6A/AD5AfID5AfID5AfID9AfoD8APkB8gPkB8gPkB8gP0B+gPwA+QHyA+QHyA+QHyA/QH5A+H/CFzzqrICptHpeAAAAAElFTkSuQmCC"

const PROJECT = { id: "prj_mock", worktree: DIR, vcs: "git", vcsDir: ".git", time: { created: T0, initialized: T0 } }

const APP_BEFORE = `export function greet(name: string) {
  return "hello " + name
}

export const VERSION = 1
`

const APP_AFTER = `export function greet(name: string) {
  const trimmed = name.trim()
  return "hello " + trimmed + "!"
}

export const VERSION = 2
`

const README_BEFORE = `# Mock project

A fixture for the OpenCode Mobile mock server.
`

const README_AFTER = `# Mock project

A deterministic fixture for the OpenCode Mobile mock server.

- one project
- two sessions
- a two-file diff
`

const UTIL_AFTER = `export const answer = 42
`

const DIFFS = [
  { file: `${DIR}/src/app.ts`, before: APP_BEFORE, after: APP_AFTER, additions: 4, deletions: 3 },
  { file: `${DIR}/README.md`, before: README_BEFORE, after: README_AFTER, additions: 6, deletions: 1 },
]

const FILES: Record<string, string> = {
  [`${DIR}/README.md`]: README_AFTER,
  [`${DIR}/src/app.ts`]: APP_AFTER,
  [`${DIR}/src/util.ts`]: UTIL_AFTER,
}

const TODOS = [
  { id: "todo_mock_1", content: "Open a file in the editor", status: "completed", priority: "high" },
  { id: "todo_mock_2", content: "Review the two-file diff", status: "in_progress", priority: "medium" },
  { id: "todo_mock_3", content: "Type a prompt and read the streamed reply", status: "pending", priority: "low" },
]

const AGENTS = [
  { name: "build", description: "Mock build agent", mode: "primary", builtIn: true, color: "primary" },
  { name: "plan", description: "Mock plan agent", mode: "primary", builtIn: true, color: "secondary" },
]

const PROVIDERS = {
  all: [{
    id: "mock",
    name: "Mock Provider",
    source: "mock",
    models: {
      "mock-model": {
        id: "mock-model",
        name: "Mock Model",
        limit: { context: 200_000, output: 8192 },
        variants: [{ id: "fast" }, { id: "think" }],
      },
    },
  }],
  default: { mock: "mock-model" },
  connected: ["mock"],
}

const COMMANDS = [
  { name: "mock", description: "Ask the mock server for a canned answer", agent: "build", model: "mock/mock-model", template: "Reply with the canned mock answer.", subtask: false },
  { name: "init", description: "Create the mock fixture notes", agent: "build", model: "mock/mock-model", template: "Initialize the mock project.", subtask: false },
]

const REPLY_CHUNKS = ["Mock reply: ", "the project changed src/app.ts and README.md. ", "Everything builds."]

function json(res: ServerResponse, status: number, body: unknown) {
  const text = JSON.stringify(body)
  res.writeHead(status, { "content-type": "application/json; charset=utf-8", "content-length": Buffer.byteLength(text), "cache-control": "no-store" })
  res.end(text)
}

function empty(res: ServerResponse, status = 204) {
  res.writeHead(status, { "cache-control": "no-store" })
  res.end()
}

function safeEqual(a: string, b: string): boolean {
  const x = Buffer.from(a)
  const y = Buffer.from(b)
  return x.length === y.length && timingSafeEqual(x, y)
}

/** `Authorization: Basic …` with the fixed user and the configured password. */
export function authorized(req: IncomingMessage, password: string): boolean {
  const m = /^Basic\s+(\S+)$/i.exec(String(req.headers.authorization ?? "").trim())
  if (!m) return false
  const decoded = Buffer.from(m[1], "base64").toString("utf8")
  const sep = decoded.indexOf(":")
  if (sep < 0) return false
  return safeEqual(decoded.slice(0, sep), USER) && safeEqual(decoded.slice(sep + 1), password)
}

function textPart(id: string, sessionID: string, messageID: string, text: string, start: number, end?: number) {
  return { id, sessionID, messageID, type: "text", text, time: { start, ...(end == null ? {} : { end }) } }
}

function caps(value: string, max: number): string {
  return value.length > max ? `${value.slice(0, max)}…` : value
}

/** Reads a small JSON body; 413/400 errors are returned, never thrown to the connection. */
function readJson(req: IncomingMessage, res: ServerResponse, timeoutMs = 5000): Promise<any | null> {
  return new Promise((resolve) => {
    const chunks: Buffer[] = []
    let size = 0
    let done = false
    const finish = (value: any | null) => {
      if (done) return
      done = true
      clearTimeout(timer)
      resolve(value)
    }
    const timer = setTimeout(() => {
      req.destroy()
      json(res, 408, { error: "Request body timed out" })
      finish(null)
    }, timeoutMs)
    req.on("data", (chunk: Buffer) => {
      size += chunk.length
      if (size > MAX_BODY) {
        req.destroy()
        json(res, 413, { error: `Request body is larger than ${MAX_BODY} bytes` })
        return finish(null)
      }
      chunks.push(chunk)
    })
    req.on("end", () => {
      if (done) return
      const text = Buffer.concat(chunks).toString("utf8")
      if (!text.trim()) return finish({})
      try {
        finish(JSON.parse(text))
      } catch {
        json(res, 400, { error: "Body is not JSON" })
        finish(null)
      }
    })
    req.on("error", () => finish(null))
    req.on("close", () => finish(null))
  })
}

function promptText(body: any): string {
  const parts = Array.isArray(body?.parts) ? body.parts : []
  const text = parts.filter((p: any) => p?.type === "text" && typeof p.text === "string").map((p: any) => p.text).join("\n")
  return caps(text.trim(), MAX_TEXT) || "(empty prompt)"
}

/** `GET /json` targets → only pages with a WebSocket debugger URL exist for CDP; files are desktop-only. */
function listDir(path: string) {
  const dir = path || DIR
  const entries = new Map<string, any>()
  for (const file of Object.keys(FILES)) {
    if (!file.startsWith(`${dir}/`)) continue
    const rest = file.slice(dir.length + 1)
    const segments = rest.split("/")
    const head = segments[0]
    const at = `${dir}/${head}`
    if (segments.length > 1) {
      if (!entries.has(head)) entries.set(head, { name: head, path: at, absolute: at, type: "directory", ignored: false })
    } else {
      entries.set(head, { name: head, path: file, absolute: file, type: "file", ignored: false })
    }
  }
  return [...entries.values()].sort((a, b) => a.type === b.type ? a.name.localeCompare(b.name) : a.type === "directory" ? -1 : 1)
}

export function parseMockArgs(argv: string[]): MockOptions & { help?: boolean } {
  const options: MockOptions & { help?: boolean } = { port: 4199, host: "127.0.0.1", password: "" }
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i]
    const next = () => {
      const value = argv[++i]
      if (value == null || value.startsWith("--")) throw new Error(`${arg} needs a value`)
      return value
    }
    if (arg === "--help" || arg === "-h") options.help = true
    else if (arg === "--port") {
      const port = Number(next())
      if (!Number.isInteger(port) || port < 0 || port > 65535) throw new Error("--port must be 0–65535")
      options.port = port
    } else if (arg === "--host") {
      const host = next()
      if (!/^[A-Za-z0-9.\-:\[\]]{1,255}$/.test(host)) throw new Error("--host must be an address like 127.0.0.1 or 0.0.0.0")
      options.host = host
    } else if (arg === "--password") {
      const password = next()
      if (!password || password.length > 200 || /[\r\n]/.test(password)) throw new Error("--password must be 1–200 chars on one line")
      options.password = password
    } else throw new Error(`unknown argument ${arg}`)
  }
  return options
}

function state() {
  let clock = T0 + 10_000
  const tick = (ms = 50) => (clock += ms)

  let sequence = 0
  let sessionSequence = 2
  const timers = new Set<NodeJS.Timeout>()
  const activeTurns = new Map<string, NodeJS.Timeout>()

  const messages = new Map<string, any[]>()
  const statuses = new Map<string, { type: string }>()

  const session1 = {
    id: "ses_mock_1", projectID: PROJECT.id, directory: DIR, title: "Mock session — editor", version: "0.1.0-mock",
    time: { created: T0 + 500, updated: T0 + 2000 }, cost: 0.0042,
    tokens: { input: 1200, output: 96, reasoning: 24, cache: { read: 0, write: 0 } },
  }
  const session2 = {
    id: "ses_mock_2", projectID: PROJECT.id, directory: DIR, title: "Mock session — empty", version: "0.1.0-mock",
    time: { created: T0 + 700, updated: T0 + 1500 },
  }
  const sessions = [session1, session2]
  statuses.set(session1.id, { type: "idle" })
  statuses.set(session2.id, { type: "idle" })

  const userInfo = {
    id: "msg_mock_user", sessionID: session1.id, role: "user", time: { created: T0 + 1000 },
    agent: "build", model: { providerID: "mock", modelID: "mock-model" },
  }
  const assistantInfo = {
    id: "msg_mock_assistant", sessionID: session1.id, role: "assistant", parentID: userInfo.id,
    time: { created: T0 + 1100, completed: T0 + 1400 }, modelID: "mock-model", providerID: "mock",
    mode: "build", agent: "build", path: { cwd: DIR, root: DIR }, cost: 0.0042, finish: "stop",
    tokens: { input: 1200, output: 96, reasoning: 24, cache: { read: 0, write: 0 } },
  }
  messages.set(session1.id, [
    {
      info: userInfo,
      parts: [
        textPart("prt_mock_user", session1.id, userInfo.id, "Show me the mock diff.", T0 + 1000, T0 + 1000),
        {
          id: "prt_mock_user_image", sessionID: session1.id, messageID: userInfo.id, type: "file",
          mime: "image/png", filename: "user-shot.png", url: USER_PNG, time: { start: T0 + 1000, end: T0 + 1000 },
        },
      ],
    },
    {
      info: assistantInfo,
      parts: [
        { id: "prt_mock_reasoning", sessionID: session1.id, messageID: assistantInfo.id, type: "reasoning", text: "Two files changed; show their diff and confirm the build.", time: { start: T0 + 1100, end: T0 + 1200 } },
        textPart("prt_mock_text", session1.id, assistantInfo.id, "The mock project changed two files: src/app.ts and README.md.", T0 + 1200, T0 + 1300),
        {
          id: "prt_mock_tool", sessionID: session1.id, messageID: assistantInfo.id, type: "tool", callID: "call_mock_1", tool: "read",
          state: {
            status: "completed", input: { filePath: `${DIR}/src/app.ts` }, raw: "", output: APP_AFTER, error: "",
            title: "Read src/app.ts", metadata: {}, time: { start: T0 + 1300, end: T0 + 1350 },
            attachments: [{
              id: "prt_mock_tool_image", sessionID: session1.id, messageID: assistantInfo.id, type: "file",
              mime: "image/png", filename: "tool-shot.png", url: TOOL_PNG, time: { start: T0 + 1300, end: T0 + 1350 },
            }],
            content: [
              { type: "text", text: "Captured a screenshot." },
              { type: "file", uri: TOOL_PNG, mime: "image/png", name: "tool-shot.png" },
            ],
          },
          time: { start: T0 + 1300, end: T0 + 1350 },
        },
      ],
    },
  ])
  messages.set(session2.id, [])

  function addMessage(sessionID: string, data: any) {
    const list = messages.get(sessionID)
    if (!list) return
    list.push(data)
    if (list.length > MAX_MESSAGES) list.splice(0, list.length - MAX_MESSAGES)
  }

  function turn(sessionID: string, prompt: string, stream: boolean): any {
    const n = ++sequence
    const created = tick()
    const user = {
      id: `msg_mock_${n}_user`, sessionID, role: "user", time: { created },
      agent: "build", model: { providerID: "mock", modelID: "mock-model" },
    }
    const userPart = textPart(`prt_mock_${n}_user`, sessionID, user.id, caps(prompt, MAX_TEXT), created, created)
    addMessage(sessionID, { info: user, parts: [userPart] })

    const assistant: any = {
      id: `msg_mock_${n}_assistant`, sessionID, role: "assistant", parentID: user.id,
      time: { created: created + 20 }, modelID: "mock-model", providerID: "mock", mode: "build", agent: "build",
      path: { cwd: DIR, root: DIR }, finish: "stop",
      tokens: { input: 1200, output: 96, reasoning: 0, cache: { read: 0, write: 0 } },
    }
    const part = textPart(`prt_mock_${n}_text`, sessionID, assistant.id, "", created + 20)
    const data = { info: assistant, parts: [part] }
    addMessage(sessionID, data)

    if (!stream) {
      part.text = REPLY_CHUNKS.join("")
      part.time.end = created + 200
      assistant.time.completed = part.time.end
      assistant.cost = 0.0042
    }
    return { data, user, userPart, part, chunks: [...REPLY_CHUNKS] }
  }

  return {
    sessions, messages, statuses, timers, activeTurns,
    tick,
    createSession(title: unknown) {
      const id = `ses_mock_${++sessionSequence}`
      const session = {
        id, projectID: PROJECT.id, directory: DIR,
        title: caps(String(title ?? "").trim(), 80) || "Mock session",
        version: "0.1.0-mock", time: { created: tick(), updated: tick() },
      }
      sessions.unshift(session)
      messages.set(id, [])
      statuses.set(id, { type: "idle" })
      return session
    },
    turn,
    addMessage,
    abort(sessionID: string) {
      const timer = activeTurns.get(sessionID)
      if (timer) {
        clearInterval(timer)
        timers.delete(timer)
        activeTurns.delete(sessionID)
      }
      if (!statuses.has(sessionID)) return false
      statuses.set(sessionID, { type: "idle" })
      return true
    },
  }
}

export async function startMockServer(options: MockOptions): Promise<MockHandle> {
  if (!options.password) throw new Error("startMockServer: password is required")
  const store = state()
  const clients = new Set<ServerResponse>()

  const emit = (type: string, properties: Record<string, unknown>) => {
    const frame = `data: ${JSON.stringify({ type, properties })}\n\n`
    for (const client of [...clients]) {
      try {
        client.write(frame)
      } catch {
        clients.delete(client)
      }
    }
  }

  const setStatus = (sessionID: string, type: string) => {
    store.statuses.set(sessionID, { type })
    emit("session.status", { sessionID, status: { type } })
  }

  const streamReply = (sessionID: string, turn: { data: any; part: any; chunks: string[] }) => {
    const { data, part, chunks } = turn
    emit("message.updated", { sessionID, info: data.info })
    emit("message.part.updated", { sessionID, part: { ...part } })
    let index = 0
    const timer = setInterval(() => {
      if (index < chunks.length) {
        const delta = chunks[index++]
        part.text += delta
        emit("message.part.updated", { sessionID, part: { ...part }, delta })
        return
      }
      clearInterval(timer)
      store.timers.delete(timer)
      store.activeTurns.delete(sessionID)
      const end = store.tick()
      part.time.end = end
      data.info.time.completed = end
      data.info.cost = 0.0042
      emit("message.part.updated", { sessionID, part: { ...part } })
      emit("message.updated", { sessionID, info: data.info })
      emit("session.idle", { sessionID })
      if (store.statuses.get(sessionID)?.type !== "idle") setStatus(sessionID, "idle")
    }, 25)
    store.timers.add(timer)
    store.activeTurns.set(sessionID, timer)
  }

  /** A prompt: record the user turn, then either replay the reply now or stream it over SSE. */
  const prompt = (sessionID: string, body: any, stream: boolean) => {
    const turn = store.turn(sessionID, promptText(body), stream)
    if (stream) {
      setStatus(sessionID, "busy")
      emit("message.updated", { sessionID, info: turn.user })
      emit("message.part.updated", { sessionID, part: turn.userPart })
      streamReply(sessionID, turn)
    }
    return turn.data
  }

  const server = createServer((req, res) => {
    handle(req, res).catch((e: any) => {
      console.error(`mock: ${caps(String(e?.message ?? e), 200)}`)
      if (!res.headersSent) json(res, 500, { error: "mock server error" })
      else res.end()
    })
  })

  async function handle(req: IncomingMessage, res: ServerResponse) {
    const url = new URL(req.url ?? "/", "http://mock")
    const path = url.pathname
    const method = req.method ?? "GET"

    // The app probes /api/info to tell 2.x from 1.x; answer 404 even without credentials so a 401
    // can't make it treat this 1.x mock as V2.
    if (path === "/api/info") return json(res, 404, { error: "not found" })

    if (!authorized(req, options.password)) {
      res.setHeader("www-authenticate", 'Basic realm="opencode"')
      return json(res, 401, { error: "unauthorized" })
    }

    if (path === "/event" && method === "GET") return eventStream(req, res)

    if (path === "/global/health" && method === "GET") return json(res, 200, { healthy: true, version: "0.1.0-mock" })
    if (path === "/project" && method === "GET") return json(res, 200, [PROJECT])
    if (path === "/project/current" && method === "GET") return json(res, 200, PROJECT)
    if (path === "/path" && method === "GET") return json(res, 200, { cwd: DIR, root: DIR, worktree: DIR, directory: DIR })
    if (path === "/vcs" && method === "GET") return json(res, 200, { branch: "mock-branch", default_branch: "main" })
    if (path === "/agent" && method === "GET") return json(res, 200, AGENTS)
    if (path === "/provider" && method === "GET") return json(res, 200, PROVIDERS)
    if (path === "/command" && method === "GET") return json(res, 200, COMMANDS)

    if (path === "/session/status" && method === "GET") {
      return json(res, 200, Object.fromEntries([...store.statuses].filter(([id]) => store.sessions.some((s) => s.id === id))))
    }

    if (path === "/session" && method === "GET") return json(res, 200, store.sessions)
    if (path === "/session" && method === "POST") {
      const body = await readJson(req, res)
      if (body == null) return
      return json(res, 200, store.createSession(body.title))
    }

    if (path === "/file" && method === "GET") {
      return json(res, 200, listDir(String(url.searchParams.get("path") ?? DIR)))
    }
    if (path === "/file/content" && method === "GET") {
      const wanted = String(url.searchParams.get("path") ?? "")
      const content = FILES[wanted]
      if (content == null) return json(res, 404, { error: "File not found" })
      return json(res, 200, { type: "text", content })
    }

    const m = /^\/session\/([^/]+)(?:\/([a-z_]+))?$/.exec(path)
    if (!m) return json(res, 404, { error: "not found" })
    const id = decodeURIComponent(m[1])
    const action = m[2] ?? ""
    const session = store.sessions.find((s) => s.id === id)
    if (!session) return json(res, 404, { error: "session not found" })

    if (!action && method === "GET") return json(res, 200, session)
    if (!action && method === "PATCH") {
      const body = await readJson(req, res)
      if (body == null) return
      const title = String(body.title ?? "").trim()
      if (title) session.title = caps(title, 80)
      session.time.updated = store.tick()
      return json(res, 200, session)
    }
    if (action === "message" && method === "GET") {
      const list = store.messages.get(id) ?? []
      const limit = Number(url.searchParams.get("limit") ?? 0)
      return json(res, 200, Number.isInteger(limit) && limit > 0 ? list.slice(-limit) : list)
    }
    if (action === "message" && method === "POST") {
      const body = await readJson(req, res)
      if (body == null) return
      const data = prompt(id, body, false)
      session.time.updated = store.tick()
      return json(res, 200, data)
    }
    if (action === "prompt_async" && method === "POST") {
      const body = await readJson(req, res)
      if (body == null) return
      prompt(id, body, true)
      session.time.updated = store.tick()
      return empty(res)
    }
    if (action === "command" && method === "POST") {
      const body = await readJson(req, res)
      if (body == null) return
      const name = String(body.command ?? "").replace(/^\//, "")
      const args = String(body.arguments ?? "")
      const data = prompt(id, `/${name}${args ? ` ${args}` : ""}`, false)
      session.time.updated = store.tick()
      return json(res, 200, data)
    }
    if (action === "diff" && method === "GET") return json(res, 200, DIFFS)
    if (action === "todo" && method === "GET") return json(res, 200, TODOS)
    if (action === "abort" && method === "POST") {
      const ok = store.abort(id)
      if (ok) emit("session.idle", { sessionID: id })
      return json(res, 200, ok)
    }
    return json(res, 404, { error: "not found" })
  }

  function eventStream(req: IncomingMessage, res: ServerResponse) {
    res.writeHead(200, {
      "content-type": "text/event-stream; charset=utf-8",
      "cache-control": "no-cache, no-transform",
      connection: "keep-alive",
      "x-accel-buffering": "no",
    })
    res.write("retry: 1000\n\n")
    clients.add(res)
    let beat: NodeJS.Timeout | null = null
    const cleanup = () => {
      if (beat) clearInterval(beat)
      clients.delete(res)
    }
    req.on("close", cleanup)
    res.on("close", cleanup)
    try {
      res.write(`data: ${JSON.stringify({ type: "server.connected", properties: {} })}\n\n`)
    } catch {
      cleanup()
      return
    }
    beat = setInterval(() => {
      try {
        res.write(`data: ${JSON.stringify({ type: "server.heartbeat", properties: {} })}\n\n`)
      } catch {
        cleanup()
      }
    }, 20_000)
    beat.unref()
  }

  await new Promise<void>((resolve, reject) => {
    server.once("error", reject)
    server.listen(options.port ?? 4199, options.host ?? "127.0.0.1", () => resolve())
  })
  const address = server.address()
  const port = typeof address === "object" && address ? address.port : options.port ?? 4199

  return {
    server,
    port,
    host: options.host ?? "127.0.0.1",
    close: () => new Promise<void>((resolve) => {
      for (const timer of store.timers) clearInterval(timer)
      store.timers.clear()
      for (const client of [...clients]) {
        try { client.end() } catch { /* gone */ }
      }
      clients.clear()
      server.closeAllConnections?.()
      server.close(() => resolve())
    }),
  }
}

// CLI
const invoked = process.argv[1] ? pathToFileURL(process.argv[1]).href === import.meta.url : false
if (invoked) {
  try {
    const options = parseMockArgs(process.argv.slice(2))
    if (options.help) {
      console.log("usage: node dist/mock.mjs --password <password> [--port 4199] [--host 127.0.0.1]")
      process.exit(0)
    }
    if (!options.password) throw new Error("--password is required (Basic auth user is opencode)")
    const mock = await startMockServer(options)
    console.log(`mock opencode server on http://${mock.host}:${mock.port} (Basic auth user ${USER})`)
    const stop = () => { mock.close().then(() => process.exit(0), () => process.exit(1)) }
    process.on("SIGINT", stop)
    process.on("SIGTERM", stop)
  } catch (e: any) {
    console.error(`mock: ${caps(String(e?.message ?? e), 300)}`)
    process.exit(1)
  }
}
