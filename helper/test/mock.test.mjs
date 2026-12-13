// Mock opencode server smoke test: start on an ephemeral port, check Basic auth and the 1.x fixtures,
// open SSE /event, prompt, see the deterministic reply delta + message.updated, shut down.
import { test } from "node:test"
import assert from "node:assert/strict"
import { parseMockArgs, startMockServer } from "../dist/test/mock.js"

const PASSWORD = "secret"
const AUTH = `Basic ${Buffer.from(`opencode:${PASSWORD}`).toString("base64")}`
const headers = { authorization: AUTH }

async function openEvents(url, signal) {
  const res = await fetch(url, { headers: { ...headers, accept: "text/event-stream" }, signal })
  assert.equal(res.status, 200)
  assert.match(res.headers.get("content-type") ?? "", /text\/event-stream/)
  const reader = res.body.getReader()
  const decoder = new TextDecoder()
  let buffer = ""
  const seen = []
  const next = async (predicate, timeoutMs = 3000) => {
    const deadline = Date.now() + timeoutMs
    while (Date.now() < deadline) {
      const end = buffer.indexOf("\n\n")
      if (end >= 0) {
        const frame = buffer.slice(0, end)
        buffer = buffer.slice(end + 2)
        for (const line of frame.split("\n")) {
          if (!line.startsWith("data: ")) continue
          const event = JSON.parse(line.slice(6))
          seen.push(event)
          if (predicate(event)) return event
        }
        continue
      }
      const read = await Promise.race([
        reader.read(),
        new Promise((_, reject) => setTimeout(() => reject(new Error("SSE timed out")), Math.max(1, deadline - Date.now()))),
      ])
      if (read.done) throw new Error("SSE closed")
      buffer += decoder.decode(read.value, { stream: true })
    }
    throw new Error("SSE timed out")
  }
  return { next, seen, close: () => reader.cancel().catch(() => {}) }
}

test("parseMockArgs validates port/host/password", () => {
  assert.deepEqual(parseMockArgs(["--port", "0", "--password", "s3cret"]), { port: 0, host: "127.0.0.1", password: "s3cret" })
  assert.equal(parseMockArgs(["--host", "0.0.0.0", "--password", "x"]).host, "0.0.0.0")
  assert.throws(() => parseMockArgs(["--port", "nope", "--password", "x"]), /--port must be/)
  assert.throws(() => parseMockArgs(["--password"]), /needs a value/)
  assert.throws(() => parseMockArgs(["--password", "x", "--bogus"]), /unknown argument/)
  assert.throws(() => parseMockArgs(["--password", "a\nb"]), /one line/)
  assert.equal(parseMockArgs(["--help"]).help, true)
})

test("mock server: auth, fixtures, prompt SSE, shutdown", async (t) => {
  const mock = await startMockServer({ port: 0, host: "127.0.0.1", password: PASSWORD })
  t.after(() => mock.close())
  const base = `http://127.0.0.1:${mock.port}`
  const get = (path, extra = {}) => fetch(`${base}${path}`, { headers: { ...headers, ...extra } })

  // Basic auth is required, and the wrong password is refused.
  assert.equal((await fetch(`${base}/session`)).status, 401)
  const wrong = await fetch(`${base}/session`, { headers: { authorization: `Basic ${Buffer.from("opencode:nope").toString("base64")}` } })
  assert.equal(wrong.status, 401)

  const health = await (await get("/global/health")).json()
  assert.equal(health.healthy, true)
  const sessions = await (await get("/session")).json()
  assert.equal(sessions.length, 2)
  assert.equal(sessions[0].id, "ses_mock_1")
  assert.equal(sessions[0].directory, "/mock/project")
  assert.equal((await (await get("/project/current")).json()).worktree, "/mock/project")
  assert.equal((await (await get("/vcs")).json()).branch, "mock-branch")
  assert.equal((await (await get("/path")).json()).cwd, "/mock/project")
  assert.equal((await (await get("/session/status")).json()).ses_mock_1.type, "idle")

  const agents = await (await get("/agent")).json()
  assert.equal(agents[0].name, "build")
  const providers = await (await get("/provider")).json()
  assert.equal(providers.connected[0], "mock")
  assert.ok(providers.all[0].models["mock-model"])
  assert.equal((await (await get("/command")).json())[0].name, "mock")

  const history = await (await get("/session/ses_mock_1/message")).json()
  assert.equal(history.length, 2)
  assert.deepEqual(history[1].parts.map((p) => p.type), ["reasoning", "text", "tool"])
  const userImage = history[0].parts.find((p) => p.type === "file")
  assert.equal(userImage.mime, "image/png")
  assert.equal(userImage.filename, "user-shot.png")
  assert.match(userImage.url, /^data:image\/png;base64,/)
  const toolPart = history[1].parts.find((p) => p.type === "tool")
  assert.equal(toolPart.state.attachments.length, 1)
  assert.equal(toolPart.state.attachments[0].filename, "tool-shot.png")
  assert.match(toolPart.state.attachments[0].url, /^data:image\/png;base64,/)
  // Two distinct images: the pager has something to swipe through.
  assert.notEqual(userImage.url, toolPart.state.attachments[0].url)
  // The 2.x-style content block carries the same image for the app's content mapping.
  const fileBlock = toolPart.state.content.find((b) => b.type === "file")
  assert.equal(fileBlock.mime, "image/png")
  assert.equal(fileBlock.uri, toolPart.state.attachments[0].url)
  const diffs = await (await get("/session/ses_mock_1/diff")).json()
  assert.equal(diffs.length, 2)
  assert.match(diffs[0].file, /\/src\/app\.ts$/)
  assert.ok(diffs[0].before.length > 0 && diffs[0].after.length > 0 && diffs[0].before !== diffs[0].after)
  const todos = await (await get("/session/ses_mock_1/todo")).json()
  assert.equal(todos.length, 3)

  const tree = await (await get("/file?path=%2Fmock%2Fproject")).json()
  assert.ok(tree.some((n) => n.name === "src" && n.type === "directory"))
  assert.ok(tree.some((n) => n.name === "README.md" && n.type === "file"))
  const content = await (await get("/file/content?path=%2Fmock%2Fproject%2Fsrc%2Fapp.ts")).json()
  assert.match(content.content, /export function greet/)
  assert.equal((await get("/file/content?path=%2Fmock%2Fproject%2Fnope.ts")).status, 404)

  // SSE: open first, then prompt; the reply arrives as deltas and a completed message.
  const controller = new AbortController()
  const events = await openEvents(`${base}/event`, controller.signal)
  try {
    const prompt = await fetch(`${base}/session/ses_mock_1/prompt_async`, {
      method: "POST",
      headers: { ...headers, "content-type": "application/json" },
      body: JSON.stringify({ parts: [{ type: "text", text: "ping" }] }),
    })
    assert.equal(prompt.status, 204)

    const first = await events.next((e) => e.type === "message.part.updated" && typeof e.properties?.delta === "string")
    assert.equal(first.properties.delta, "Mock reply: ")
    assert.equal(first.properties.part.messageID, "msg_mock_1_assistant")

    const updated = await events.next((e) => e.type === "message.updated" && e.properties?.info?.id === "msg_mock_1_assistant" && e.properties.info.time?.completed)
    assert.equal(updated.properties.info.sessionID, "ses_mock_1")
    assert.equal(updated.properties.info.role, "assistant")

    const idle = await events.next((e) => e.type === "session.idle")
    assert.equal(idle.properties.sessionID, "ses_mock_1")

    const after = await (await get("/session/ses_mock_1/message")).json()
    assert.equal(after.length, 4)
    assert.equal(after[2].parts[0].text, "ping")
    assert.equal(after[3].parts[0].text, "Mock reply: the project changed src/app.ts and README.md. Everything builds.")
    assert.equal((await (await get("/session/status")).json()).ses_mock_1.type, "idle")
  } finally {
    await events.close()
    controller.abort()
  }

  assert.equal(await (await fetch(`${base}/session/ses_mock_1/abort`, { method: "POST", headers })).json(), true)
})
