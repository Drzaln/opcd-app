<!-- ship: v0.1.90 (versionCode 91) -->

# PROGRESS — OpenCode Mobile (Android)

**What:** native Kotlin/Compose Android client for an opencode server (Mac). **Code editor that saves
to the Mac (CodeMirror 6)**, sessions, live chat (SSE), files + code viewer, diffs, git commit, search,
offline cache, notifications.

**Repo:** git@github.com:Drzaln/opcd-app.git · **Package:** `dev.opencode.mobile` · single `:app` module.

**Stack (pinned, don't bump blindly):** Kotlin 2.2.20 · AGP 8.13.0 · Gradle 8.13 · compose-bom
2025.09.00 · minSdk 26 · compile/target 36 · Retrofit 2.11 · OkHttp 4.12 · kotlinx.serialization
1.7.3 · Room 2.8.5 · Prism4j 2.0.0 · java-diff-utils 4.12 · DataStore 1.1.1 · JUnit 4.13.2 (tests only).
**Vendored JS (not in Gradle):** xterm.js 5.5.0 (`assets/terminal/`), CodeMirror 6 bundle
(`assets/editor/editor.js`, built by esbuild 0.28.2 from `tools/editor-bundle/`, exact versions in its
`package-lock.json` and `assets/editor/NOTICE.txt`; state 6.7.6 · view 6.43.15 · language 6.13.1).

**Build/ship:** `make build` · `make release` · `make ship` (`scripts/ship.sh` bumps version, builds,
pushes `main`, tags `v*`; CI builds + GitHub Release). Say "ship it" → always run `make ship`
after updating this file.

## Architecture (where things live)

- `OpenCodeApp` — owns `ServerStore` (prefs), `OpenCodeRepository` (HTTP/SSE), `CacheStore` (Room).
- `MainActivity` — NavHost + `Routes` (servers→sessions→chat/files/file/diff, **code**, **editor**).
  Bottom nav = `ui/common/AppBottomBar` (**Code · Sessions · Beads · Terminal · Settings**; `AppNavRail` on
  short landscape screens). Routes include `beads/{serverId}`.
- `AppViewModel` — servers list, active server, `currentDirectory`, notifications toggle, `probe()`.
- `data/model/Dtos.kt` — all kotlinx DTOs.
- `data/net/`: `OpenCodeApi` (app-facing compat client — auto-detects 1.x vs 2.0), `OpenCodeV1Api`
  (Retrofit, 1.x routes), `OpenCodeV2Api` (Retrofit, `/api/*` 2.0 routes returning raw `JsonElement`),
  `OpenCodeRepository` (client cache + SSE + reconnect + V2 event mapping), `ServerStore` (DataStore),
  `NsdDiscovery` (mDNS).
- `data/cache/CacheStore.kt` — Room key/json cache (sessions, messages).
- `notify/` — notification channels + `SessionWatchService` (foreground SSE watcher).
- `ui/common/` — `CodeHighlighter` (Prism4j), `Markdown`, `DiffLines`, `CodeBlock`, `shortenPath`,
  `ConnectionIndicator`.
- `ui/{servers,sessions,chat,files,file,diff,settings,beads}/` — screens + their ViewModels.
  `ui/beads/`: `BeadsScreen` + `BeadsViewModel` + `BeadsModel` (Beads kanban through the Mac helper;
  wire parsing in `data/model/Beads.kt` + `data/net/BeadsJson.kt`, cache key `beads:<server>:<dir>`).
- `ui/editor/` — the code editor (see "Code editor" below): `EditorViewModel` (activity-scoped per
  server + folder: tabs, save/conflict state, git), `EditorWebView` (CodeMirror WebView + bridge),
  `EditorScreen` (phone route, tabs, key row, dialogs, palette, Changes/Commit), `CodeScreen` (Code tab:
  phone tree / wide IDE layout).
- `data/net/FileWriter.kt` (read + save + `EditorFiles` pure helpers), `PtyOneShot.kt` (one-shot PTY
  command runner shared with `GitRunner`), `GitRunner` (branch, status, diff, commit).

## opencode 2.0 (V2 API) support

The app speaks **both** API generations and picks one per server by probing `/api/info` (2.0 answers
JSON `{version}`; 1.x 404s → fall back to 1.x). All mapping lives in `data/net/OpenCodeApi.kt`, which
exposes the same app-facing methods and returns the existing internal DTOs, so screens/ViewModels are
unchanged. V2 payloads are parsed as raw `JsonElement` (see `OpenCodeV2Api.kt`) and mapped to V1 shapes.

V2 differences that matter (verified against 2.0.26):

- **Base path:** everything moves under `/api/…`; the bare root serves the web UI (HTML), which is
  what produced the old `Unexpected JSON token … had '<'` crash.
- **Instance routing:** sessions/files accept `?directory=<path>`, but `vcs`/`agent`/`provider`/`model`/
  `fs/*`/`pty`/`permission` take a nested `?location[directory]=<path>` (OkHttp leaves the brackets).
- **Envelopes:** most routes return `{location, data}` or `{data, cursor}`; `/api/project` returns a
  bare array.
- **Sessions:** `location.directory`, nested `tokens`, `model{id,providerID}`, `agent` string;
  status is `/api/session/active` (`{data:{<id>:{type:"running"}}}` → mapped to busy/idle).
- **Messages are a different model:** `{type:"user|assistant", content:[{type:"text|reasoning|tool"}]}`
  (no `parts`/`role`). Mapped to the app's `MessageData`/`Part` (tool `state.content[]` joined to
  `output`); reasoning/tool/text render unchanged. User messages carry attachments in
  `files:[{data,mime,source,name?}]`; inline images are rebuilt as `data:<mime>;base64,…` file parts
  so the chat renders them (and `file://` sources keep an openable `source.path`).
  **Quirk:** the endpoint returns **newest-first**
  (`order=desc` by default) — the client reverses each page to ascending and uses `cursor.next` for
  load-older, or the chat renders reversed.
- **Sending:** `/api/session/{id}/prompt` `{text, files:[{uri,name}]}` (no inline model/agent) — the
  client first POSTs `/agent` and `/model`; commands go to `/api/session/{id}/command` `{name,text}`;
  abort is `/interrupt`. Model payloads are `Model.Ref` `{id, providerID, variant?}` — reasoning
  variants (low/medium/high/xhigh/max) come from `/api/model` → `variants[].id` and apply to both
  prompt and command turns.
- **Files:** `/api/fs/list` `{path,type}` (dirs have a trailing `/`), `/api/fs/read/<path>` returns
  raw bytes (content sniffed for binary), `/api/fs/find?type=file|directory`. **No content grep** →
  the Content search tab returns nothing.
- **Diff:** `/api/session/{id}/diff` returns a unified-diff `patch` per file (not full before/after) →
  `DiffLines.parsePatch` renders it.
- **PTY:** create/list/delete under `/api/pty`; websocket `/api/pty/{id}/connect?location[directory]=&
  cursor=&ticket=`, ticket from `POST /api/pty/{id}/connect-token`; shells from `/api/config/shell`.
- **Prompts:** permissions are `/api/permission/request` + `/api/session/{id}/permission/{requestID}/reply`
  `{decision}`; agent **questions are now "forms"** (`/api/form`, reply `/api/session/{id}/form/{formID}/
  reply {answer:{<key>:value}}`) — mapped back onto the existing question UI (options carry their
  `value`, fields their `key`).
- **Events:** `data: {"id","type","data"}` with types like `session.text.delta`, `session.step.*`,
  `session.tool.*`, `session.execution.*`, `session.usage.updated`, `permission.asked`, `form.created`.
  `OpenCodeRepository` maps these onto the V1 event names the UI already understands: text/reasoning
  deltas, tool calls, steps and the user's message → live `message.updated` / `message.part.updated`
  patches (`V2LiveEvents`); `execution.started/succeeded` → status busy/idle; forms/permissions →
  prompt shapes (`V2EventMap.kt` — `permission.replied` carries `data.requestID`, not `id`, and
  `form.created` nests the form under `data.form`).
- **Removed in 2.0 (degraded):** todos (panel empty), content grep, session share/unshare links.
- **Robustness:** the API client buffers GET bodies and retries once on `IOException` (e.g. a
  mid-stream cut surfaced as `unexpected end of stream`) — SSE and `/fs/read/` are excluded so
  streams stay streaming and large file reads aren't buffered.

## Server integration (hard-won facts)

1. **Instance routing:** pass `?directory=<abs path>` on nearly every call (sessions, messages,
   prompt_async, command, diff, abort, todos, file list/content, status, SSE). Global: `/global/health`,
   `/project`. The app keeps `AppViewModel.currentDirectory` (folder picker on Sessions screen — a
   tappable card that opens a scrollable bottom sheet; filter box when >6 projects, active folder
   check-marked, "Server default" + custom path; `switchDirectory()` clears stale sessions on change).
2. **SSE:** event type is inside the JSON body — `data: {"type":"...","properties":{...}}` — NOT the SSE
   `event:` field. `/event` also takes `?directory=`.
3. **Prompt body:** must include the part discriminator. Json config is
   `ignoreUnknownKeys=true; explicitNulls=false; encodeDefaults=true` (the last two are required —
   `type` has a default and would otherwise be omitted → HTTP 400 "Expected { readonly type ... }").
   Body: `{"parts":[{"type":"text","text":"..."}]}`.
4. **Session diff:** `/session/{id}/diff[?messageID=]` returns `FileDiff{file,before,after,additions,
   deletions}` where `before`/`after` are FULL file contents → compute line diffs client-side
   (`ui/common/DiffLines.kt`). `messageID` must be a **user** message (server requires `role==="user"`).
5. **Realtime both ways:** the Mac must expose a shared server the TUI and app both attach to.
   **1.x:** run the TUI on a fixed port (`OPENCODE_SERVER_PASSWORD=… opencode --hostname <ip> --port 4096`).
   **2.0:** configure the background service once (`opencode service set hostname/port/password` then
   `opencode service start`) and run plain `opencode` — it attaches to that service. A separate
   `opencode serve` is a different process/event-bus → no live TUI↔app sync. (Linux box: see `README.linux.md`.)
6. **Auth:** HTTP Basic (`opencode` user + password). 401 otherwise.
7. **Totals formula** (matches TUI `sidebar/context.tsx`): tokens = last assistant message
   `input+output+reasoning+cache.read+cache.write`; % = tokens / model `limit.context`;
   $ = `session.cost`.
8. **Polymorphic fields:** an assistant message's `summary` is a **boolean** (`true`), a user
   message's is an object — the DTO types it as `JsonElement`. Messages are also decoded
   **per-item** (bad entries skipped) so one mismatch can't break the whole chat.
9. **Message pagination:** `GET /session/{id}/message?limit=N` returns the newest N messages
   (ascending) and sets `X-Next-Cursor` (+ `Link rel=next`) when older ones exist. Next page:
   `?limit=N&before=<cursor>` (opaque base64 cursor; **`before` requires `limit` or → 400**).
   Cursor is a message id+timestamp; `X-Next-Cursor` is absent when there's no more. Chat loads
   PAGE_SIZE=50 and keeps already-loaded older pages when refreshing.
10. **Permissions:** live event is `permission.asked` on 1.18.31 (older servers emit
    `permission.updated` with a different shape: `title`/`pattern` instead of
    `permission`/`patterns`). Reply: legacy `POST /session/{id}/permissions/{permissionID}`
    `{"response":"once"|"always"|"reject"}` (works on 1.18.31, primary) → fallback
    `POST /permission/{requestID}/reply` `{"reply":…}`. Pending list: `GET /permission`
    (404s on older servers → ignored). Replied event: `permission.replied`.
    On 2.x the payload is `{sessionID, requestID, reply}` (not `id`), and `form.created` nests the
    form under `data.form` — reading the wrong field left an answered prompt (and its notification)
    visible forever on other connected devices. Mapping + regression test: `data/net/V2EventMap.kt`.
11. **File/attachment parts:** `{"type":"file","mime","filename","url"}` with a
    `data:<mime>;base64,…` URL for phone-local files — accepted by `prompt_async` and persisted.
    Server-side file parts come back with `source.path` (openable) or a `data:` URL (rendered).
12. **Questions (the agent's `ask` tool):** live event `question.asked` with
    `{id, sessionID, questions:[{question, header, options:[{label,description}], multiple?, custom?}],
    tool}`. Pending: `GET /question`. Answer: `POST /question/{id}/reply {"answers":[["label",…],…]}`
    (one string-array per question, in order). Dismiss: `POST /question/{id}/reject` (no body).
    Events `question.replied` / `question.rejected` carry `requestID`. (Perms and questions are
    separate blocking prompts — the app renders whichever arrives first.)
13. **Session actions:** `POST /session/{id}/fork` `{messageID?}` → new `Session`;
    `POST /session/{id}/revert` `{messageID}` and `POST /session/{id}/unrevert` → `Session`
    (a non-null `session.revert` means a revert is staged); `DELETE /session/{id}/message/{messageID}`.
    Share: `POST/DELETE /session/{id}/share` → `Session.share = {url}` (host `opncd.ai`).
    **Quirk:** on 1.18.31 `unshare` returns 200 but `session.share` stays populated — mask it locally.
14. **Battery:** polling is skipped while the SSE stream is live (any event, incl. `server.heartbeat`,
    within 45 s), with a 5-minute safety reconcile. Sessions/files screens are on-demand only.
15. **Terminal (PTY):** `GET/POST /pty` (create body `{command?,args?,cwd?,title?,env?}` → default
    shell when empty), `DELETE /pty/{id}`, `PUT /pty/{id}` `{size:{rows,cols}}`, `GET /pty/shells`.
    Live I/O is a WebSocket: `ws(s)://<host>/pty/{id}/connect?directory=&cursor=` — Basic auth header
    works (or `?auth_token=<base64(user:pass)>`; `POST /pty/{id}/connect-token` issues a 60 s ticket).
    Server→client frames are raw UTF-8; one control frame is `0x00` + JSON `{"cursor":N}` (end of
    replay). Client→server frames are UTF-8 input. The emulator lives in `terminal/`
    (`TerminalEmulator` + `OkHttpPtyTransport`); resize goes over REST, not the socket.
    The grid renders with a bundled **JetBrainsMono Nerd Font Mono**
    (`res/font/jetbrains_mono_nerd_{regular,bold}.ttf`, OFL-1.1) so zsh/powerline prompt glyphs
    render instead of tofu; PTYs are created as **login** interactive shells (`-l`, or no command
    → server default `$SHELL`) so dotfiles/aliases/PATH match the local terminal.
    **Rendering:** the canvas viewport is measured by the `BoxWithConstraints` that wraps *only* the
    canvas (not the whole column) so `rows`/`cols` match the visible area — measuring the full column
    over-reported `rows` by the key/status rows and pushed the prompt below the canvas. Output is
    scrolled with a plain `verticalScroll` + a tall `Canvas` (native fling, no custom drag detector),
    and a `RowLayoutCache` skips re-building/re-measuring rows whose cells didn't change (the
    per-frame `AnnotatedString` rebuild was the main jank source).
16b. **Two terminal renderers** (top-bar ⋮ → Renderer, persisted as `ServerStore.terminalRenderer`,
    default `xterm`):
    - **`native`** — the Compose `Canvas` + `TerminalEmulator` described in 15. Compact ANSI/xterm
      subset: no DEC graphics charset, no mouse reporting, no device-status replies, no hardware-key
      handling (soft keyboard only), 2000-line scrollback.
    - **`xterm`** — `ui/terminal/XtermTerminalView.kt`: a WebView running vendored **xterm.js 5.5.0**
      (`app/src/main/assets/terminal/{xterm.js,xterm.css,addon-fit.js}`, MIT, see
      `assets/terminal/NOTICE.txt`). Full xterm fidelity: reflow, mouse, DEC charset, bracketed
      paste, IME, hardware keys, 8000-line scrollback + search. Kotlin still owns the WebSocket
      (auth + 1.x/2.x URL split stay in one place); the page is fed the raw PTY stream and calls back
      for input/resize.
      **The engine is inlined, not fetched:** `readSeed()` splices `xterm.js`/`xterm.css`/`addon-fit.js`
      into `terminal.html`'s `<link>`/`<script src>` tags before loading. Loading them as subresources
      depended on `shouldInterceptRequest` serving a fake `https://terminal.local/` origin — if any of
      that misfires the engine never loads and the terminal is silently blank. Inlining keeps the
      critical path free of subresources; the only intercepted request left is the **optional font**,
      served from `res/font` via `openRawResource` (no second 2.4 MB copy in assets; `file://` can't
      reach `res/` on targetSdk 30+). A font failure is logged, not fatal — xterm falls back to
      system monospace. `/favicon.ico` is answered with a silent 204 (it is a normal browser request,
      not an error).
      **★ Gotcha — load the page only when the view has a size.** `loadDataWithBaseURL` used to run in
      the WebView factory, i.e. while the view was still **0×0** (Compose creates it during measure).
      The page then established a **0-height layout viewport**: `window.innerHeight` was 667 but
      `getComputedStyle(documentElement).height` was `0px`, so `height: 100%` resolved to 0, `#term`
      collapsed to its 10 px padding, `fit()` produced **1 row**, and the shell's whole output was
      painted into a 10 px strip at the top-left — and it never recovered however the view was resized.
      Fix: load via `addOnLayoutChangeListener` on the first non-zero layout (+ immediate load if
      already sized, guarded so it loads once). Belt-and-braces: `#term` is `position: fixed` (sized
      from the visual viewport, which stays correct even when the document box collapses).
      **Version gate:** the 5.5 bundle uses ES2020 (`?.`, `??`) so it needs **Chromium 80+** —
      the engine is a *parse* error below that. `MIN_WEBVIEW_CHROME` + `webViewChromeMajor()` (parsed
      from the default user agent) make `TerminalScreen` fall back to the native canvas with an
      explanatory banner instead.
      **Rendering:** `lineHeight: 1.34` (the native renderer's 16sp/12sp ratio) so Nerd Font powerline
      glyphs don't overlap neighbouring rows, plus `term.refresh()` after a fit to clear stale cells.
      Diagnostics (verified on-device, Android 16 / Chromium 154): `console.*` is forwarded by
      `WebChromeClient.onConsoleMessage` to logcat tag **`XtermTerminal`** — `OC start host=… cols=…
      rows=…` and `OC first-write chars=… rows=…` are the two lines that pinpoint geometry vs. stream
      problems. Plus `window.onerror`/`onunhandledrejection`, `onReceivedError/HttpError` (main frame),
      a 7 s "never reported ready" watchdog, and a red banner over the terminal with a **Use native
      renderer** button. The bottom bar shows `xterm ready · 50×34 · no output received` when the
      engine started but nothing has been streamed yet.
    **Renderer plumbing:** `TerminalViewModel.setRawMode(raw)` flips the output sink and re-attaches
    (full replay, so the newly selected renderer starts clean); in raw mode bytes go to a bounded
    `Channel<String>` (`rawOutput`) instead of the emulator, so a WebView that is still loading simply
    drains the backlog when it reports ready (`consumeRawDropped()` → `reattach()` if it overflowed).
    `attachGeneration` is bumped per attach; the WebView prepends `__ocReset()` to the first chunk of a
    new generation so a reconnect doesn't duplicate the replay. Output is coalesced to one
    `evaluateJavascript` per 16 ms (base64 → `atob` → `TextDecoder`), because a build log arrives as
    thousands of tiny chunks.
    `Ansi16` and `KeyRow` are `internal` so both renderers share them (`KeyRow(showCtrl = false)` in
    xterm mode — xterm handles ctrl itself).
    **Threading:** PTY parsing runs on `Dispatchers.Default.limitedParallelism(1)` in the ViewModel;
    `TerminalEmulator` guards every mutation/read on an internal lock (`write`/`resize`/`reset` are
    `synchronized`, the UI draws inside `readLocked { … }`), so a background writer can't mutate rows
    mid-frame. `attach()` cancels + joins the previous socket before `reset()`.
    **Resize (keyboard):** shrinking/growing the grid scrolls rows to/from scrollback (like a real
    terminal's SIGWINCH) instead of dropping the bottom rows, so opening the keyboard no longer loses
    the prompt and `totalLines` stays constant (the viewport doesn't jump).
    **Gotcha:** the grid lives in a plain (non-`State`) emulator object, so a `LazyColumn` item
     that only reads it will be *skipped* by Compose and never redraw — read the `frame` State inside
     the item scope (or the list stays blank while data is actually arriving). The terminal canvas does
     this in its draw lambda (`@Suppress("UNUSED_EXPRESSION") frameState.value`).
16. **OpenCode Go plan usage (Settings → OpenCode Go):** `GET https://opencode.ai/zen/go/v1/usage`
    with `Authorization: Bearer <go-api-key>` returns
    `{"usage":{"rolling":{status,percent,resetsAt},"weekly":{…},"monthly":{…}}}` — 5h/weekly/monthly
    percentages. This is the **provider endpoint on opencode.ai**, NOT the local server (which has
    no usage route and never exposes credentials), so the app stores the Go key itself
    (`ServerStore` `opencode_go_api_key`, from the user's Zen console) and calls it directly via
    `data/net/GoUsageClient.kt`. Poll-based (no SSE): refresh on open/save/resume + every 60 s while
    the Settings screen is visible. Aggregate only — no per-model breakdown / balance.
17. **Git branch:** current branch is `GET /vcs?directory=` → `{branch, default_branch}` (both
    `null` outside a repo → hide the UI). The server exposes **no** branch-mutating route
    (`/vcs` is GET-only; POST falls through to the web SPA), so switching/creating runs git through
    a one-shot PTY: `POST /pty` `{command:"sh",args:["-c","<git cmd>; printf '__OC_EXIT__%s\n' $?"],
    cwd,title:"git"}` → connect `ws /pty/{id}/connect` → collect stdout/stderr until close → parse
    exit code. `data/net/GitRunner.kt` wraps this (ANSI-stripped, timeout, deletes the pty).
    Branch names are validated (`^[A-Za-z0-9/_.-]+$`, no leading `-`, no `..`) before interpolation.
    Use `git --no-pager -c color.ui=false` — a TTY otherwise starts a pager and emits terminal
    control sequences.
    **Gotcha:** the server reaps a PTY the instant its command exits, so a fast git command is gone
    before the WebSocket handshake finishes (connect 404 → OkHttp `Expected HTTP 101 response but
    was '404 Not Found'`). Append `sleep 60` after the exit marker and stop reading as soon as the
    marker matches (don't wait for socket close).

18. **Writing files (the editor's save path).** Checked both generations (Nov 2026):
    - **opencode 1.x:** no write route — `/file`, `/file/content`, `/file/status` are all GET.
      `/file/content` also returns *decoded* text, not the bytes on disk, so 1.x **reads** through the
      PTY too (exact bytes, base64 between markers).
    - **opencode 2.0.x / 2.1.x:** only `fs/list`, `fs/read`, `fs/find`. `/api/fs/read/<path>` returns
      exact bytes (used for reads + hashing on all 2.x).
    - **opencode 2.2+ (verified 2.2.6):** `POST /api/experimental/fs/write?location[directory]=&path=`
      with the raw body (`application/octet-stream`) → `{location, data:{path}}`. Advertised in
      `/openapi.json` as operationId `experimental.fs.write`, which is how `OpenCodeApi.supportsFileWrite()`
      detects it. **Caveats:** it writes **in place** (same inode — not atomic), creates parent dirs, and
      is **not confined to the location** (`path=../x` happily wrote outside the project), so the
      client must validate paths itself (`EditorFiles.resolve`). Experimental = may change.
    - **PTY writer (1.x, 2.0, 2.1):** `sh -c` script (`EditorFiles.writeScript`): `stty -echo`; refuse
      symlinks/non-files; re-hash the target and compare with the hash the editor opened (conflict →
      `__OC_CONFLICT__<hash>`, exit 9, nothing written); print `__OC_READY__`; `base64 -d > "$T"` where
      `$T` is a hidden temp file **in the same directory**; copy the mode (`stat -c %a` then BSD
      `stat -f %Lp`); `mv -f "$T" "$F"`; print `__OC_HASH__<sha256>`. The phone waits for READY, streams
      base64 in **76-char lines** (canonical-mode TTY lines max out at MAX_CANON = 1024 on macOS),
      64 lines per WebSocket frame, then `\x04` (EOF). `trap` removes the temp file on exit/HUP.
      Measured locally: 2 MB in ~0.4 s, no echo, exec bit preserved, never truncates the target.
    - **Paths:** passed as single-quoted words prefixed `./` (so a leading `-` can't be an option),
      never interpolated raw. Rejected before any request: `..` segments, absolute paths outside the
      project folder, `~`, NUL, CR/LF (`EditorFiles.resolve`, unit-tested).
    - **Verification:** success is reported only when the on-disk SHA-256 (script output, or a re-read
      on the native route) equals the phone's hash of the bytes it sent. Limits: 2 MB, UTF-8 text only
      (NUL byte or invalid UTF-8 = binary → read-only).
    - **Quirks found on the way:** `POST /api/pty/{id}/connect-token` answers `ForbiddenError "Invalid PTY
      connect token request"` on 2.2.6 (the app already falls back to Basic auth on the socket); the
      server appends `-l` to PTY args, which harmlessly becomes `$0` of `sh -c`. Every directory you hit
      with `?location[directory]=` is remembered as a **project** by the server.

## Code editor (Phase 1)

- **Engine:** CodeMirror 6 in a WebView, same recipe as the xterm terminal: `editor.js` inlined into
  `editor.html` (`readEditorSeed`), font served from `res/font` via `shouldInterceptRequest`
  (`https://editor.local/font`), page loaded on the first non-zero layout, `console.*` → logcat tag
  **`CodeEditor`**, Chromium 80+ gate (`MIN_WEBVIEW_CHROME`) else a banner + the read-only viewer.
- **Bridge:** Kotlin → JS `__ocLoad(path, b64, lang, line[, savedB64])`, `__ocShow`, `__ocClose`,
  `__ocGetText(id, path)`, `__ocSaved(id, path)`, `__ocSetTheme(json)`, `__ocSetFontSize(px)`,
  `__ocSetWrap`, `__ocInsert(b64)`, `__ocCommand(name)` (undo, redo, insertTab, indentMore/Less,
  toggleComment, find, goToLine, left, right, selectAll, addCursorAbove/Below, simplifySelection,
  selectNextOccurrence, copyLineDown, moveLineUp/Down). JS → Kotlin (`AndroidEditor`): `onReady`,
  `onChange(path, dirty, hash)`, `onSaveRequested`, `onCursor(line, col)`, `onCommand("palette"|
  "closeTab")`, `onText(id, path, text)`, `onSnapshot(path, text)`, `onFocus`, `onError`. Text goes
  Kotlin → JS base64 (like the terminal); JS → Kotlin as a plain string.
- **State lives in `EditorViewModel`**, not the WebView: per tab the on-disk text + hash and the latest
  unsaved snapshot (the page posts one 1.5 s after edits). Whenever the WebView is recreated
  (navigating away, layout switch) `onEditorReady()` drops queued commands and replays every tab.
  Undo history is per tab (one `EditorState` per tab in JS) and is lost only when the page is rebuilt.
- **Save flow:** `save()` → `GetText(id)` → `onText` → `FileWriter.save(path, text, baseHash)` →
  `Saved(hash)` (page marks that exact doc as saved, so typing during a save stays dirty) |
  `Conflict(remote)` → dialog **Reload / Overwrite / Show diff** (`DiffLines.compute`) | `Failed(reason)`.
- **Line endings:** CRLF files keep CRLF (`EditorState.lineSeparator` + `sliceDoc()`); indent unit is
  detected per file. Ligatures of the Nerd Font are disabled in the editor.
- **Theme:** colors come from `OcTheme.colors` as CSS variables, so light/dark switches live. New roles
  added for the mockups: `textBody`, `lineNumber`, `accent`, `accentSoft`, `link`, `warning`,
  `errorText`/`errorBg`, `editorLine` (selection), `editorActiveLine`, `popup`/`popupBorder`, `syntax.*`.
  `textSecondary` stays the *muted* role (mockup "text muted" #9AA4B2); mockup "text secondary"
  #C9D1D9 is `textBody`. Bg/border moved to #0E1116 / #262C36; `errorContainer` = #3A1D20 / #FFB4AE.
- **Navigation:** Code tab (`Routes.CODE`) = tree (+ Recent) on phones, IDE layout at ≥ 720 dp
  (tree 240 dp │ editor │ Terminal/Git panel 190 dp; 300 dp right slot at ≥ 1000 dp; nav rail instead
  of the bottom bar when height < 600 dp). `Routes.EDITOR` (`path`, `line`) is the phone editor; on wide
  screens it renders the IDE layout and opens the file in place. Chat file links and diff file
  headers/lines open the editor at that line. The old viewer stays at `Routes.FILE` (long-press →
  View read-only).
- **Comments & multi-cursor:** `toggleComment` is language-aware — line tokens for TS/JS/Kotlin/YAML
  and `.env`, block tokens for CSS/XML/Markdown; JSON/plain declare none, so it is a no-op there.
  Dotenv files (`.env`, `.env.*`, `*.env`) use a small no-highlight stream language that only supplies
  the `#` comment token. It applies to every selection range in one transaction (one undo step).
  Multi-selection was already enabled (`allowMultipleSelections` + `rectangularSelection`); the
  accessory row now exposes `//`, `⇡`, `⇣`, `Sel+`, and `__ocCommand` also has addCursorAbove/Below,
  simplifySelection, selectNextOccurrence, copyLineDown and moveLineUp/Down. Hardware: Ctrl+/, Ctrl+D,
  Ctrl+Alt+↑/↓, Esc (collapse), Alt+↑/↓ (move line), Shift+Alt+↓ (duplicate line).
  Built + unit-tested only; hardware multi-cursor on the user's Android tablet keyboard still needs a
  device check. (`opencode-android-app-4mf`)
- **Git:** `/vcs` for the branch + `git status --porcelain` (PTY) for "N changed"; Changes list → per-file
  `git diff HEAD` (untracked: `--no-index /dev/null`) rendered with `DiffLines.parsePatch`; Commit… runs
  `git add -A && git commit -q -m '<quoted>'`. No push.

### Markdown preview (viewer + editor)

- One renderer: `ui/common/Markdown.kt` (`MarkdownText` blocks + `MarkdownPreview` scroll/selection
  wrapper, 760 dp cap). Chat, the read-only viewer and the editor all use it. Headings, lists, tables,
  quotes, rules, `[links]` and code blocks render; images show as links (no image fetch yet).
- Read-only viewer (`FileViewerScreen`): eye/`<>` toggle in the language strip for `.md`/`.mdx`/`.markdown`.
- Editor: `EditorViewModel.preview` (`EditorPreview`) + `togglePreview()`; the eye action sits in the
  phone app bar, the wide Code header and the ⋮ menu, only while a Markdown tab is active. Text comes
  from the existing `GetText(id)` → `onText` round trip, refreshed 350 ms after `onChange` (cap
  200 KB → "too large to preview"). Opening it sends `EditorCommand.Blur` (`document.activeElement.blur()`)
  so the IME doesn't type into a hidden CodeMirror. The pane is a resizable split when the editor area
  is ≥ 720 dp (Ctrl/divider, `editor.preview` `PaneState`), otherwise it covers the editor; the WebView
  stays composed either way (no reload, undo history intact). Switching to a non-Markdown tab closes it.
- Verified on Medium_Phone (1080×2400): toggle on/off, overlay rendering, close button; and on the wide
  layout (1280×800 dp, both via `wm size` on the phone and Medium_Tablet, dark + light): real split
  beside the editor, typing updates the pane, Ctrl+Z reverts both. Not tested: very large Markdown
  (> 200 KB, shows the "too large" note), hardware-keyboard typing while the phone overlay is open.
- Dark-theme fix: list rows and table headers had no explicit color and inherited Material's default
  `LocalContentColor` (black), which vanished on the dark background in the (unwrapped) editor pane.
  `MarkdownText` now provides `LocalContentColor = OcTheme.colors.textBody` and those blocks set
  `onSurface` too. Re-checked on Medium_Tablet in dark mode.

### HTML preview (viewer)

- `ui/file/HtmlPreview.kt`: the read-only viewer's eye toggle also handles `.html`/`.htm`. Rendered in
  its **own WebView**, deliberately without the editor's `AndroidEditor` JS bridge (file content is not
  app code). JS + DOM storage on; file/content access off; mixed content refused; multiple windows off.
- Main document is `loadDataWithBaseURL` on `https://preview.local/<file folder>/`, so relative
  CSS/JS/images resolve through `shouldInterceptRequest` → `FileWriter.readBytes` (path-checked by
  `EditorFiles.resolve`, 8 MB/asset, 10 s timeout, `Cache-Control: no-store`). Only GETs for that fake
  host are served; every other http(s) request gets 404, so pages can't phone home. Non-http(s)
  schemes (`data:`, `blob:`, `about:`) must return null from the interceptor — returning 404 there
  broke the main `data:` document (`ERR_HTTP_RESPONSE_CODE_FAILURE`). Links to other project pages load
  in place; external links go to the system browser.
- **Fullscreen** (also offered for Markdown previews, and only outside the embedded review pane):
  hides the app bar + system bars (`WindowCompat` immersive, transient bars by swipe) and shows a small
  exit FAB; Back exits fullscreen first, the second Back leaves the viewer. State is `rememberSaveable`
  per path; bars are restored on dispose.
- Verified on Medium_Tablet (dark): a test page's relative CSS, PNG and JS all loaded; JS-on-click and
  the script's on-load text worked; fullscreen hid both bars, Back restored the viewer. Unit tests cover
  base URL/folder encoding, path traversal rejection and MIME/encoding maps
  (`ui/file/HtmlPreviewAssetsTest.kt`). Not tested: external-link hand-off, a page that navigates itself
  to another project page, and the phone-width route (same composable as the tablet route).

### Image preview in Code

- Raster image paths (`PreviewPolicy`: png/jpg/jpeg/gif/webp/avif/bmp/ico/heic/heif) open as
  read-only **image tabs** from the Code tree, Recent, Go to file, git/diff links and the phone
  editor route. `EditorLanguage.IMAGE` (`EditorTab.isImage`); `EditorViewModel.openImage` resolves
  the path with `EditorFiles.resolve` and skips the text read; tabs persist in `EditorWorkspace`
  and restore without a file read.
- The CodeMirror WebView stays composed under the preview (undo, per-tab state, LSP survive) but is
  made non-interactive (`EditorWebView(interactive = false)`: non-focusable + `Blur`) with cleared
  semantics; the opaque `ImagePreview` overlay consumes pointer events. Image tabs have no save
  button/key row/LSP status, show an image tab icon and `Image · Preview` status, and their ⋮ menu is
  Go to file / Open in viewer / Close tab. `ImagePreview` caps at the existing 16 MB image / 24 MP
  decode limits. `restoreWorkspace()` now loads the empty-folder key too, so tabs (text and image)
  restore under **Server default** as well.
- Verified on Medium_Tablet (AVD, 1280×720 dp, light) against opencode 2.6.6: tree PNG opens with
  the real WebView alive underneath, image ↔ Markdown tab switching keeps CodeMirror content, and
  the image viewer menu opens the read-only viewer. (Earlier: apksim tablet + phone; apksim WebView
  is blank.)

## Phase 2 — optional Mac helper (slices 1–4 built: pairing + TypeScript + format on save, Metro, adb, device screen + emulators; then iOS simulators slice 1)

**Built (branch `feat/mac-helper`):** `helper/` (Node/TS, esbuild → `dist/helper.mjs`, `npm start`,
`npm test`; see `helper/README.md` for setup, security and the wire protocol).
- **Pairing:** `/helper/pair/start` → the phone shows the 4-digit code, the Mac shows an osascript
  Allow/Deny dialog with the same code (terminal `y/N` fallback); `/helper/pair/wait` → bearer token,
  stored hashed in `~/.config/opencode-mobile-helper/devices.json`. App side: `HelperManager`
  (`data/net/HelperClient.kt`, owned by `OpenCodeApp`, follows the active server from `AppViewModel`),
  pairing per server in `ServerStore.helperPairing`, **Settings → Mac helper** (status, Pair with the
  code dialog, Unpair, Format on save). The helper is looked up at the opencode server's host, :4097.
- **TypeScript:** `@codemirror/lsp-client` 6.3.1 in the editor bundle; JS ↔ `AndroidEditor.onLsp` ↔
  `EditorViewModel.lspSend` ↔ helper `lsp.send` ↔ `typescript-language-server --stdio`, and back via
  `lsp.message` notifications → `__ocLspRecv`. A session starts when the helper is Ready, the page is
  up and a TS/JS tab is open; every page (re)load gets a fresh session (a server can't be initialized
  twice). Completions, hover, signature help, diagnostics (gutter + squiggles, ⋮ → Problems), go to
  definition (opens the target file as a tab), find references, format document, **project-wide
  rename** (our own: lsp-client's rename only edits files on screen, which with one shared view would
  half-rename a project — `__ocRenameTo` opens every file in the WorkspaceEdit as a tab and edits it;
  nothing is saved automatically). Status shows "TypeScript · LSP ready".
- **Format on save:** before writing, `format {root, path, text}` (Prettier with the project's config,
  then `eslint --fix` if the project has ESLint); the editor applies the result as one minimal edit
  (`__ocReplace`, cursor kept on its line) and marks it saved.
- **Gotchas:** tab switches must always go through Kotlin (`onOpenFile` → `vm.open`/`select`), never
  `__ocShow` from JS — otherwise the header/path bar and the visible doc disagree. Renaming at an
  *imported* name gives a local alias (`A as B`), like VS Code. Without a `tsconfig.json`, tsserver only
  knows open files and their imports, so cross-file rename/references need a tsconfig (normal projects
  have one). `typescript@7` (native) has no `tsserver.js`; the helper pins 5.9.3 as its fallback.
- **Verified** on the emulator (helper on 127.0.0.1 with the loopback-only auto-approve): pair →
  Connected; LSP ready on `Signup.tsx`; diagnostics; completions popup (`toUpperCase`); format on save
  (Mac file = Prettier output, tab clean); go to definition into an unopened file; rename at the
  definition updated both files, saved, verified on disk. **Physical device** (vivo I2219 over Tailscale
on 4G, real opencode service on :4096, helper on the Mac's Tailscale IP): found → paired via the real
macOS Allow dialog → Connected; LSP ready on `Signup.tsx`; completions (`trim…`); format on save
(Prettier output on disk). A save with formatting took ~10 s over 4G (format + write + verify are
separate round trips).

**Slice 2 — Metro (`tuc.3`, commit `070c734`):**
- **Helper** (`helper/src/metro.ts`): `MetroManager`, one Metro per project root, owned by the helper
  (not the socket) so a 4G drop doesn't kill the bundler. `metro.status|start|stop|reload`;
  `metro.log` / `metro.status` notifications go to every connected phone. Detection from
  `package.json` (Expo → `expo start`, unless the start script is `react-native start`; else
  `react-native start`; otherwise refused), run from `node_modules/.bin` (else `npx --no-install`) in
  its own process group with `FORCE_COLOR=0` (not `NO_COLOR` too — Node then warns on every worker; not
  `CI` — Expo disables reloads). Ready = `GET /status` → `packager-status:running`; a port already
  serving Metro is reported as `external`. 2000-line ring buffer; ANSI stripped; CR-repainted bundle
  progress collapsed into one entry; info/warn/error classification, code-frame lines take the level
  of the error above (`frame`, not counted). Reload = `POST /reload` (fallback `r` on stdin). Stop =
  SIGTERM to the group, SIGKILL after 4 s; requested stops report `stopped`, crashes `exited`. The
  helper stops all Metros on SIGINT/SIGTERM/SIGHUP.
- **App** (`ui/editor/Metro.kt`): `MetroController` (on `EditorViewModel.metro`) mirrors the helper —
  `metro.status` on connect / panel open (state + last 500 lines), notifications after; a new run
  (`starting`) clears the old log. `MetroPanel`: status dot + command, Start / Reload / Stop, All ·
  Problems filter, Clear, log rows (errors on `errorBg`, warnings in `warning`), follows the tail until
  you scroll up. Wide Code layout: a **Metro** tab in the bottom panel (green dot while running, red
  count of unseen errors). Phones: a **Metro** app-bar button on the Code tab and in the editor route
  (same dot/badge) opening `MetroSheet`. All of it only while the helper is Ready and advertises
  `metro`.
- **Fixed on the way (slice 1 bug):** `HelperManager` launched one coroutine per incoming message, so
  notifications could be reordered (Metro code frames came out shuffled; LSP traffic was exposed to
  the same race). Now one unlimited channel + one forwarder.
- **Verified:** `npm test` (4 tests; the new one drives detect → start → running → error line →
  catch-up → reload → stop against a stand-in `react-native start`). Real Expo SDK (blank-typescript
  template, scratch folder) through a loopback helper: start → running, `GET /status`, a broken
  import → "Android Bundling failed" + "Unable to resolve" as errors with the code frame attached,
  reload via HTTP, stop closes the port. Emulator (Medium_Phone, `make serve`, loopback helper,
  stand-in Metro in the scratch project): non-RN folder → "Not a React Native or Expo project",
  Start → Running with highlighted warn/error, log survives an app reinstall (catch-up), Reload,
  Stop → port free, unseen-error badge on the app-bar icon, wide layout Metro tab. **Physical phone**
  (vivo I2219, release build, real helper on the Tailscale IP, user's opencode service): the scratch
  Expo project detected as `npx expo start`; Start → Running; a broken import + bundle request →
  "Android Bundling failed" / "Unable to resolve" in red with the code frame, Problems (2); Reload;
  Stop → port free. Found there: the phone sheet opened half-expanded, so the followed tail sat below
  the screen — `MetroSheet` now skips the partial state. Not tried: a real RN app on a device
  fetching the bundle (needs adb — next slice).

**Slice 3 — adb: devices, build & run, logcat (`tuc.4`, commit `80933de`):**
- **Helper** (`helper/src/adb.ts`): adb found via `OC_HELPER_ADB` (tests), `ANDROID_HOME` /
  `ANDROID_SDK_ROOT`, `~/Library/Android/sdk`, Homebrew, PATH; `/helper/info` adds the `adb` feature
  only when it exists. `adb.devices` (parsed `devices -l`: serial, state, model, usb/wifi/emulator),
  `adb.pair` (6-digit code, Android 11+ wireless debugging), QR pairing (`adb.qrStart` /
  `adb.qrCancel` + `adb.qr` progress, feature `adbqr`, `helper/src/adbqr.ts`: looks the scanning phone up
  with BOTH `adb mdns services` and macOS `dns-sd`, since adb's mDNS often sees nothing with Tailscale's
  utun interfaces up, and runs `adb connect` itself after pairing; app: Connect… → QR code tab, ZXing
  core renders the code), `adb.connect`, `adb.disconnect`,
  `adb.reverse`; hosts/ports/serials validated (no shell, `execFile`). **Build & run** (`run.*`,
  helper-owned per project root like Metro, `run.log` / `run.status` to every phone): Expo →
  `expo run:android --device <serial> --no-bundler`, React Native → `react-native run-android
  --deviceId <serial> --no-packager`, else `./gradlew installDebug` (root or `android/`); always
  `ANDROID_SERIAL`, `ANDROID_HOME` filled in when a launchd helper lacks it, `adb reverse tcp:8081`
  first so the app reaches the helper's Metro. Gradle's stderr isn't treated as red; only real
  failures are. **Logcat** (`logcat.start|stop`, owned by the connection — a view, not a job): modes
  App JS (`ReactNativeJS ReactNative AndroidRuntime:E Expo`), Errors (`*:E`), All (`*:I`); a filtered
  backlog from `logcat -d` first (`-T N` counts lines *before* the tag filter, so a quiet app's JS lines
  fell out of it), then `-T 1` live; batched every 250 ms, max 300 lines per batch, the rest counted as
  skipped.
- **Metro reload fixed** (slice 2 bug found here): Expo's dev server has no `POST /reload` — it answered
  with a manifest (200), so Reload "succeeded" and did nothing. Reload now broadcasts
  `{version: 2, method: "reload"}` on the dev server's `/message` socket (what Metro's `r` key does;
  Expo and the RN CLI both have it), then falls back to `/reload` (non-JSON reply only) and `r` on stdin.
- **App** (`ui/editor/Android.kt`): `AndroidController` (on `EditorViewModel.android`) — devices,
  selection (first ready device by default; kept while it's still listed), Run/Stop mirrored like
  Metro (a new run clears the log), logcat stream opened only while the Logcat tab is on screen
  (restarted on device/mode change; lines that arrive before `logcat.start` replies with the id are
  held and merged — the backlog races the reply), lines shown as `HH:mm:ss L Tag: msg`, text filter,
  Clear, skipped-lines note. **Connect…** dialog: host prefilled with this phone's Tailscale IPv4
  (100.64/10 from `NetworkInterface`), port 5555, optional pairing port + code → `adb pair` then
  `adb connect`. Wide layout: **Android** tab in the bottom panel (dot while building, red count of
  unseen errors); phones: an **Android** app-bar button (Code tab + editor) opening `AndroidSheet`.
  Shared `LogLineRow` / `FilterChipText` with Metro.
- **Verified:** `npm test` (5 tests; the new one runs a fake adb + fake gradlew: device parsing,
  connect ok/refused/bad host, pair code check, Gradle build with `ANDROID_SERIAL` and no false red
  lines, logcat backlog first then live info/warn/error). App unit test `AndroidLogcatTest`. Emulator
  (Medium_Phone, loopback helper, real adb; the user's phone was also attached over USB, so the
  emulator was picked explicitly — nothing was installed on the phone): in the scratch Expo project,
  Metro Start, Android → Emulator → **Run** = real `expo run:android` (prebuild + Gradle, BUILD
  SUCCESSFUL in 40 s, warnings orange, no red) → installed and launched on the emulator, bundle served
  by the helper's Metro through `adb reverse`; Metro **Reload** re-ran the app (logs + LogBox toasts);
  **Logcat** App JS showed the app's `console.log/warn/error` as info/warn/error; Errors mode streams
  live. Known: a reload only reaches an app that's in the foreground (Android pauses a background RN
  app), so with app and editor on the same phone, switch to the app, then it reloads on its next
  Fast Refresh / Reload. **Physical phone** (vivo I2219, release
  build, real helper over Tailscale, phone also on USB to the Mac): the Android sheet listed
  "I2219 · USB"; **Run** in the scratch Expo project built and installed the app on the phone itself
  (Google Play Protect asked to scan the unknown app — the user answered it on the phone; expect that
  prompt on first install of a debug build), launched it with its bundle from the helper's Metro over
  `adb reverse`; a reload brought its `console.log/warn/error` into **Logcat → App JS** in OpenCode on
  the same phone (the filtered backlog took ~2 s on the vivo). Test app uninstalled and the reverse
  removed afterwards. Not tried: wireless pairing (Android's wireless debugging needs the phone on
  Wi-Fi), the vivo's floating assistant bubble can cover the sheet's Run button (tap just above it).

**Slice 4 — live device screen + emulators on the Mac (`tuc.5`, branch `feat/mac-helper`):**
- **Screen, helper** (`helper/src/screen.ts`): scrcpy-server from the user's Homebrew `scrcpy`
  (`SCRCPY_SERVER_PATH` or `/opt/homebrew/share/scrcpy/scrcpy-server`; version from `scrcpy
  --version`, the server insists on an exact match) — chosen over the emulator's gRPC because it works
  for emulators *and* phones and needs no npm dependency. `screen.start {serial, maxSize 800,
  bitRate 1.5 Mbps, maxFps 30}` pushes the jar, `adb forward`s a random `scrcpy_<scid>` socket, starts
  `app_process … Server <ver> tunnel_forward=true audio=false control=true video_codec=h264`, connects
  video then control (the server sends its header only after **both** are connected), reads the
  device name, codec id and the first session packet, then relays H.264 packets as binary WebSocket
  frames `[kind:1][pts:8][data]` (1 config, 2 frame, 3 key frame). **scrcpy 5 stream format** (found
  by probing — differs from 3.x): after the codec id, a 12-byte *session* packet (bit 63 set:
  `[flags][width][height]`, again on every rotation), and media packets use bit 62 = config, bit 61 =
  key frame. Touch (`INJECT_TOUCH_EVENT`, 32 bytes) and keys (`INJECT_KEYCODE` back/home/recents/menu)
  go back on the control socket, coordinates scaled from the app's view to the current session size.
  Back-pressure: if the phone's socket has > 2 MB buffered, reading pauses (frames aren't dropped — a
  dropped H.264 frame smears until the next key frame). One screen per connection; `stop()` landing
  mid-`start()` aborts at every step (a stopped session once went on to spawn an orphan server).
- **Screen, app** (`ui/editor/Screen.kt`): `HelperManager.binaryListener` (OkHttp reader thread, in
  order) → `H264Decoder` (MediaCodec `video/avc` on the SurfaceView's surface, low-latency on API 30+,
  rebuilt when a new config packet arrives after rotation; output-format crop → aspect ratio). The
  stream runs while the surface exists and a device is picked; touches are taken in the *Initial*
  pointer pass (otherwise the bottom sheet turns a swipe into a sheet drag); toolbar Back · Home ·
  Recents · Dev menu · Stop. Shown as a **Screen** tab in the Android panel/sheet, and in the wide
  layout's reserved right column (≥ 1000 dp). A USB/Wi-Fi device whose model matches `Build.MODEL` is
  "the phone you're holding": the stream doesn't auto-start there.
- **Emulators** (`helper/src/emu.ts`, asked for mid-slice: *"select emulator with configurable
  avdslim"*): `emu.list` (AVDs from `emulator -list-avds` + which serial each runs as, via `adb emu avd
  name`; whether `avdslim` is installed), `emu.start {avd, headless, cold, ram, slim}` → `avdslim start
  <avd> --ram=… [--headless] [--cold] [--no-slim]` (always naming the AVD — without one avdslim picks
  the first; with no avdslim: `emulator -avd … -memory … -no-audio -no-boot-anim [-no-window]
  [-no-snapshot-load]`), boot confirmed through `sys.boot_completed` (avdslim `--no-slim` exits right
  after spawning), `emu.stop` → `avdslim stop` with stdin closed (it asks "save a Golden Snapshot?
  [y/N]"; with stdin open it waited forever) and success only once adb no longer lists the serial.
  Emulator commands get the account's real home/`ANDROID_AVD_HOME`, whatever HOME the helper runs
  with. App: the device dropdown lists "Emulators on the Mac · avdslim" — **Start <AVD>…** (dialog:
  Headless, Cold boot, Slim after boot, RAM; remembered for the session) or **Stop <AVD>**; a booted
  emulator is selected automatically.
- **Verified:** `npm test` (8 tests: scrcpy control-message layout, the scrcpy 5 packet parser incl.
  session packets across chunk boundaries, emu list/start/stop with a fake emulator + fake avdslim, plus
  everything from earlier slices). Real scrcpy 5.0.1 against a headless emulator: 358×800 session,
  config + key frame + frames, Home key injected; repeated start/stop and a client dropping mid-start
  leave no server, forward or `app_process` behind. Emulator (Medium_Phone running the app, loopback
  helper): dropdown listed the three AVDs; **Start Redmi_Note_13_pro** through avdslim (headless, slim
  off for the test) → emulator-5556 → **Screen** showed its live home screen; a tap opened Chrome on it,
  a swipe opened its app drawer (after the Initial-pass fix), Home/Stop worked; closing the sheet
  stopped the stream; `emu.start`/`emu.stop` round trip (boot ~6 s from snapshot, stop 2.5 s, gone from
  adb). Fixed on the way: decoder thread crashed on `InterruptedException` at stop.
- **Incidents (test environment):** `avdslim start --help` doesn't print help — it launched
  Medium_Phone and began slimming it; undone with `avdslim restore emulator-5554` (50 packages and the
  changed settings restored). Afterwards the emulator showed Google's setup "Sign in with ease" screen
  once (left untouched, pressed Home).
- **Physical phone** (vivo I2219, release build, real helper over Tailscale): dropdown → **Start
  Medium_Phone** (headless, slim off) through avdslim → "Medium_Phone is up" after ~9 s and selected;
  **Screen** streamed the headless emulator to the phone over Tailscale; a swipe opened its app drawer,
  Home worked; **Stop Medium_Phone** from the phone shut it down. Bugs found there and fixed: tapping
  the stream's Stop left the scrcpy server running — `onDispose` read the `wanted` state delegate at
  dispose time (already false) and skipped `screen.stop`; now the flag is captured when the effect
  starts. Hardening from the same hunt: the app always sends `screen.stop`; the helper keeps one
  session per device across connections (a new start replaces an orphan) and pings every WebSocket
  every 20 s, terminating dead ones (a half-open Tailscale socket can't keep a stream alive); session
  start/stop are logged with the server's pid. After the fix: live 1 server → Stop 0 → closing the
  sheet 0.
- **Not verified:** the ≥ 1000 dp right-column placement on a real tablet (same composable as the tab;
  no tablet-width AVD here), rotation of the mirrored device, streaming over 4G (tested over Wi-Fi +
  Tailscale), a phone as the mirrored device, avdslim's slimming path through the app (only `--no-slim` was run).

**Phase 2 is complete** (all five `tuc` slices). Design notes below are kept for reference.

### Device MCP for agent testing (`opencode-android-app-5sl`)

Asked for: agents should test the app on emulators/simulators without Maestro/Appium/Detox. Built as
an MCP server inside the helper; all four phases done.

- **Server:** `helper/src/mcp.ts` → `dist/mcp.mjs` (stdio `McpServer`; node process is spawned by the
  MCP client, *not* by the helper daemon, so `opcd-expose` is not involved). 30 tools over the existing
  `adb.ts`/`emu.ts`/`sim.ts`: `devices`, `snapshot` (compact a11y tree in dp + PNG in one call),
  `ui_dump`, `screenshot`, `tap`/`long_press`/`swipe`/`type_text`/`key`, `wait_for`, `logcat`,
  `crashes`, `emulator_*`/`sim_*`, `install`/`launch`/`stop_app`/`clear_data`/`grant`,
  `set_window`(phone/tablet7/tablet10/reset)/`rotate`/`dark_mode`/`font_scale`, `build_and_run`, and
  `webview_targets`/`webview_eval` (CDP).
- **Selector grammar** (pure in `mcp/selector.ts`): bare string = text substring, `{text}`, `{id}`
  (resource-id suffix), `{desc}`, `{point:{x,y}}`. `tap` refuses 0 or 2+ matches and lists candidates.
  `ui_dump` is selector-filtered and node-capped; never dump the full XML. Bounds are dp.
- **Build lock:** `RunManager` now takes a cross-process lock under
  `$TMPDIR/opencode-mobile-helper/run-<sha1>.lock` (pid + 6 h stale check), because the HTTP helper and
  the MCP server are separate processes and would otherwise run two Gradle builds on one project.
  `RunManager.wait()` exists for `build_and_run`.
- **App affordances (debug only):** `ui/common/OcTags.kt` constants + `testTagsAsResourceId` on the root
  when `BuildConfig.DEBUG` (needs `buildFeatures.buildConfig = true`; AGP 8 doesn't emit `BuildConfig`
  otherwise); `app/src/debug/AndroidManifest.xml` handles `oc://code|sessions|chat|file|settings[?server,
  dir,session,path,line]` (release merged manifest has no `oc` scheme); `DebugRoutes.kt` parses and
  navigates once (rotation replay guarded); `WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)`.
  Tags present on device: `oc.tab.*`, `oc.sessions.*`, `oc.session.row`, `oc.chat.*`, `oc.code.*`,
  `oc.editor.tabs`, `oc.files.*`, `oc.search`.
- **Mock server:** `helper/src/mock.ts` → `dist/mock.mjs` (`--port`, `--password`; Basic auth). One
  deterministic 1.x project, 2 sessions, text/reasoning/tool parts, 2-file full before/after diff,
  todos, agents/providers/commands, SSE reply on prompt. No `/pty`, so V1 editor file-open against the
  mock 404s — use a real server for Code/terminal WebViews; the app caches the protocol per process, so
  restart it after swapping mock ↔ real.
- **CDP:** `webview_targets` lists `https://editor.local/` (CodeMirror) and `https://terminal.local/`
  (xterm); pages have no `<title>`, so identify by label + URL. `webview_eval` uses an ephemeral
  `adb forward` to `webview_devtools_remote_<pid>`, removes it in `finally`, caps results at 8 k and
  refuses builds without WebView debugging.
- **Config:** `~/.config/opencode/opencode.jsonc` → `mcp.device = {type: local, command: ["node",
  "<repo>/helper/dist/mcp.mjs"]}`. `opencode mcp list` shows it connected; `npm run build` produces all
  three bundles.
- **Verified:** helper 61/61 tests (selector/commands/CDP pure + mock smoke + stdio e2e); on
  Medium_Tablet (1280×800 dp) the full loop devices → snapshot → tap → type → wait_for → logcat →
  set_window → theme; `oc://` links land in chat/code/file/settings; CDP `.cm-content != null` true,
  xterm `__ocReset` function, throwing expression returns a structured exception; iOS iPad (A16) sim:
  list/start/install/launch/screenshot/dark_mode/stop.
- **Not verified:** `clear_data` success path (avoided wiping the shared app), `set_window` partial-
  failure rollback (code review only), USB phone, `build_and_run` on this repo (fixture used to avoid a
  concurrent build).

**Chat media (`opencode-android-app-asl`):** so an agent's screenshots are visible on the tablet.
- `data/net/ToolContent.kt` splits a tool's `state.content` into text + `Part(type="file")` attachments;
  used by both `V2LiveEvents` (`session.tool.success/failed`) and `OpenCodeApi.mapContent` (reload), so
  images survive live streaming and refetch. Text-only output unchanged. V1 `state.attachments` already
  decoded; `ToolCard` now renders it.
- `ui/chat/Media.kt`: `mediaImages(parts)` / `sessionImages(messages)` = direct image file parts +
  tool attachments, same `data:`/`RemoteImagePolicy` allow-list, deduped by URL, message order.
  `ui/chat/MediaUi.kt`: 112 dp grid sheet + `HorizontalPager` (`N / total`, swipe, close), tool-card
  thumbnail strip (140 dp) opens the tool's own pager.
- `RemoteImages` now owns data-URL decode too, behind a 24 MB LRU keyed by SHA-256(url), 1600 px sample —
  inline parts, tool thumbs and the gallery share it instead of decoding a screenshot three times.
- Mock fixture gained a user image and a tool `state.content` file block; tests: `ToolContentTest`,
  `V2ContentMappingTest`, `MediaTest`, `V2LiveEventsTest` tool-image case; helper 61/61.
- Verified on Medium_Tablet against `make mock`: badge 2, grid paints both, pager 1/2 → 2/2, tool thumb
  opens 1/1, empty session has no button. V2 against a real 2.5.1 server: mapping unit-tested only.
- Tags `oc.chat.media` / `oc.media.grid` exist but `testTagsAsResourceId` is applied to the main window
  only, so uiautomator does not see tags inside `ModalBottomSheet` (grid verified by content-desc).
- Inside a collapsed activity card, tool thumbnails appear after expanding it; the Media button is
  always one tap from the chat.

**MCP status in Settings (`opencode-android-app-e7j`):** the app had no MCP visibility. `Settings →
MCP servers` now lists every configured server with state and error text.- API: 2.x `GET /api/mcp` (envelope `data:[{name,status:{status,error?}}]`), 1.x `GET /mcp`
  (`{name:{status,error?}}`); `data/net/McpStatus.kt` normalizes both (blank names dropped, unknown
  status kept, sorted connected → needs_auth → needs_client_registration → failed → disabled → other).
- UI: `ui/settings/McpServers.kt` — status dot + label, monospace name, error capped at 3 lines with
  Show more/less; refresh button; "No MCP servers configured" / "no MCP status route" states; last
  list kept on refresh failure. Loads on open and when server/directory changes; no polling.
- Verified against real opencode 2.5.1 on Medium_Tablet: `device` + `codebase-memory-mcp` Connected,
  `chord` Failed with its full error; tag `oc.settings.mcp`. Unit tests `McpServersTest` cover both
  wire shapes, ordering and malformed payloads.

**Media zoom (`opencode-android-app-zzh`):** the full-screen media pager now supports pinch (1–6×),
double-tap 1× ↔ 2.5×, clamped panning, and disables page swipes while zoomed (hint "Pinch to zoom
out"). `transformable(canPan = { scale > 1 })` is essential: without it the transformable consumed
horizontal drags at 1× and the pager never swiped. Verified on Medium_Tablet (swipe 1/2 → 2/2 at 1×,
stays put while zoomed, resumes after zoom-out).

### App improvement batch 1 (`opencode-android-app-1cu.*`)

First five of ten selected improvements; all verified on Medium_Tablet.

- **Pinch for agents (`1cu.1`):** `device_pinch` in the helper MCP drives two pointers through
  scrcpy's control protocol (control-only server, no video) — center/start/end distance, angle and
  duration, display-rotation aware. `mcp/gestures.ts` is pure and tested; unsupported devices get a
  clear error, and the server survives bad calls. Verified 200→600 pinch zooms the patterned mock
  image and 600→200 returns to fit. Mock images are now patterned so zoom is visible in screenshots.
- **Media actions (`1cu.2`):** grid overflow/long-press and pager actions: **Save to Downloads**
  (SAF), **Share** (FileProvider temp in `cacheDir/media`, 24 h sweep), **Open message** (scrolls to
  the turn, pages older messages, 1.8 s highlight; hidden for the tool-card pager). Data URLs decode
  in memory, http(s) reuse the image client, byte caps/MIME sniffing in `MediaBytes.kt`. Verified:
  saved file SHA-256 matches the fixture, share chooser says "Sharing image", jump lands on
  `oc.media.target`.
- **Workspace restore (`1cu.6`):** open tabs + active file + cursor line persist per server+folder in
  SharedPreferences (`editor_workspace`, 500 ms debounce). Restore reads quietly, skips missing files
  and never blocks the UI; unsaved buffers are not restored. Verified: open AGENTS.md + README.md,
  `am force-stop`, relaunch → both tabs back, README active (CDP text check).
- **Markdown images (`1cu.8`):** `![alt](url)` renders as an inline image outside code fences, capped
  at 320 dp / 8 per part with an overflow count. Only `data:image/*` and `RemoteImagePolicy` http(s);
  project-relative paths resolve in the file viewer/editor preview, everything else stays alt/link.
  Taps open the shared zoom viewer. Verified in the file viewer with a data-URL image (rendered and
  opened full-screen).
- **Credential encryption (`1cu.9`):** server passwords, Go key, helper tokens and terminal-profile
  env are AES-GCM sealed with an AndroidKeyStore key (`enc:v1:`); reads migrate legacy plaintext
  lazily, corrupt values are treated as absent with one warning. Verified on-device: DataStore XML
  has `enc:v1:` entries and no plaintext password. Caveats: a secret is only migrated on first read
  (unvisited fields stay plaintext), restored backups cannot be decrypted, and a Keystore failure
  falls back to plaintext with a warning.
- **Media polish (`1cu.3`):** pager swipe-down dismiss at 1× (drag/fade, blocked while zoomed), a
  bottom thumbnail strip with current outline and page sync, and **Ask agent** in the grid/pager
  (attaches the image to the composer, cross-session via a scoped ask queue, never sends or opens the
  IME). Verified on Medium_Tablet: strip navigation 1/2 ↔ 2/2, swipe dismiss returns to the sheet,
  Ask shows the attachment chip with `mInputShown=false`.
- **Media viewer + multi-image attach:** the pager now lays out its top toolbar, image band and
  bottom thumbnail strip as separate rows, so neither the controls nor the strip cover the image.
  The composer's Photos/Files pickers use `PickMultipleVisualMedia` / `OpenMultipleDocuments`, and
  `ChatViewModel.addAttachments` resolves and appends the whole list in order with dedupe. Verified on
  the phone emulator: 3 photos picked → 3 chips → send; pager 1/2 ↔ 2/2 with the image fully between
  the controls and strip.
- **Command palette (`1cu.5`):** `Ctrl+Shift+P`/`Ctrl+K` overlay (activity shortcut route, works with
  WebView focus) with recent actions, tabs, settings, current-directory sessions, debounced
  `findFiles` and commands. Arrows/Enter/Esc/tap; files open in the editor. Verified: opens over the
  Code editor, file search + Enter opens the file. Known gap: closing it leaves CodeMirror's DOM
  focus on `BODY` (activeElement), so a follow-up focus-restore hook is needed.
- **Chat dock in Code (`1cu.4`):** side column at ≥1000 dp (`Chat | Device` when the helper offers a
  screen), resizable/hideable via `SplitPane`; bottom-panel Chat tab at 720–999 dp; Ctrl+Shift+J.
  Reuses the real `ChatViewModel` (one SSE subscriber, ref-counted foreground) through an embedded
  `ChatScreen`; Ask agent prefills the dock instead of navigating. Verified on Medium_Tablet with CDP
  + IME state: open, Ask, streaming and drag-resize all keep editor focus/caret/IME; dock width stays
  constant while streaming; portrait tab keeps the editor above it.
- **Chat search (`1cu.7`):** Ctrl+F / top-bar search over loaded messages (text, reasoning, tool
  title/output/error, attachment names) with highlighted snippets, count, arrows/Enter/tap jump
  (reuses the media reveal path), and Load-older when more exists. Closing restores list focus and
  hides the IME. Verified on tablet and phone; `search covers loaded messages` note when paginated.
- **Big-session performance (`1cu.10`):** `ChatTurnCache` keeps unchanged turn instances and only
  regroups the changed tail; `SessionImagesCache` extracts the gallery incrementally; history/cache
  decode and encode moved off the main thread. A 16 MB `messages:` cache row silently vanished on load
  (`Row too big to fit into CursorWindow`), so `CacheStore` now caps readable rows at 1.5 MB and stores
  the newest tail (24 MB payload trim unchanged). JVM 1000-message benchmark: grouping 0.27 → 0.015 ms,
  gallery 0.36 → 0.022 ms, cached frame 0.16 → 0.043 ms; tablet first render median 150 → 65 ms, scroll
  frame times unchanged.


### iOS simulators — slice 1 (`opencode-android-app-scg`)

Asked after Phase 2: "is it possible to have iOS simulator with simslim like the android emulator?"
Slice 1 = everything except the live screen.
- **Helper `sim.ts`:** `findXcrun` (`xcrun --find simctl`, cached 60 s; `OC_HELPER_XCRUN` for tests) →
  feature `ios` (advertised even without adb). `listSims` = `simctl list devices available -j`, iOS
  runtimes only, booted first, newest runtime first; `simslim list --json --booted` adds `slim`
  (`managedDisabled > 0`) and `memory` — simslim can only read the state of a *running* simulator, so
  `slim` is null while it's off. `SimulatorManager.start`: slim → `simslim on <udid>` (reconfigures while
  off, then boots — one step, ~17 s first time); stock → `simslim off <udid>` (also boots) then
  `simslim boot` (no-op "already booted"); no simslim → `simctl boot` + `bootstatus -b`; `window` →
  `open -a Simulator --args -CurrentDeviceUDID`. `stop` → `simslim shutdown` / `simctl shutdown`,
  verified against the list. Notifications `sim.log` / `sim.status`.
- **A UDID is a "serial":** `run.start` with a UDID → `expo run:ios --device <udid> --no-bundler` /
  `react-native run-ios --udid <udid> --no-packager` (no `adb reverse`, no `ANDROID_SERIAL`, `LANG`
  defaulted to UTF-8 for CocoaPods); plain gradle/Xcode projects → "needs an Expo or React Native
  project". `run.status` adds `detectedIos` / `detectIosError`. `logcat.start` with a UDID → `SimLogStream`
  (`simctl spawn <udid> log stream --style compact --predicate …`, backlog from `log show --last 5m`,
  same batching and `logcat.*` notifications); lines compacted to `HH:MM:SS L Process: [sub:cat] msg`
  (RN's `com.facebook.react.log` bracket dropped). Predicates: App JS = RN subsystem or the app's
  errors; Errors = errors/faults from processes under `/Containers/Bundle/Application/`; All = everything
  those processes log (the simulator's own daemons are never shown — they're hundreds of lines/s).
  `screen.start` refuses a UDID.
- **App:** booted simulators are merged into the device list as `AdbDevice(transport = "ios")`
  ("<name> · iOS · slim · 0.9 GB"), so Run / Logs reuse the Android panel; a "iOS simulators on the Mac
  · simslim" section lists Start…/Stop; `StartSimulatorDialog` (Slim, Show the Simulator window). The
  Logcat chip reads "Logs" for a simulator; the Screen tab / right column explain it's not available
  yet. `AndroidController.available` = adb **or** ios.
- **Tests:** helper test 7 (fake `xcrun` + fake `simslim` with a booted.json state file): list/sort/slim,
  already-running and bad-UDID refusals, stock start = `off` then `boot`, slim start = `on`, stop, Logs
  backlog + live lines and levels, screen refusal, `detectedIos` / iOS detect error. 9/9 pass.
- **Test environment:** a throwaway simulator "OC Helper Test" (`simctl create`, iPhone 17 / iOS 27.0)
  was used for every real run, so the user's simulators were never booted or slimmed.
- **Verified on the Mac** (loopback helper, scratch Expo SDK 58 blank-typescript project): `sim.list`
  (11 simulators, booted one with slim/memory); simslim slim start (~17 s), stock start (`off` → boots,
  6 s), stop (0.4 s); Metro start, then **real `expo run:ios --device <udid> --no-bundler`**: prebuild,
  CocoaPods, Xcode "Build Succeeded", installed and launched on the simulator → `succeeded`. Logs
  (App JS) showed `hello from the iOS simulator` / the `console.warn` line and the app's UIKit errors;
  a Metro reload re-ran the JS and the lines arrived again. `console.warn` comes through os_log at the
  same type as `console.log`, so it's not orange in Logs (Metro's log has it as a warning).
- **Verified on the physical phone** (vivo I2219, release build over USB install, real helper on the
  Tailscale IP, user's opencode service started for the test and stopped after): the device list showed
  "OC Helper Test · iOS · stock · 14.6 GB" as a device plus the "iOS simulators on the Mac · simslim"
  section (all 11); **Stop OC Helper Test** → "Stopped OC Helper Test" (simctl: Shutdown);
  **Start OC Helper Test…** → dialog (Slim on, window off) → "OC Helper Test is up", auto-selected,
  Run line switched to `npx expo run:ios --device 1206A158-…`, the tab reads **Logs**; launching the app
  on the simulator streamed its log live to the phone (with Metro off: "No script URL provided…" as an
  error); Screen shows the "not available for iOS simulators yet" message. Run wasn't pressed from the
  phone: the open folder was the user's `test-expo` (an iOS build would add `ios/` to it) — the iOS
  build itself was verified on the Mac above.
- **Not verified:** `react-native run-ios` (CLI path; only Expo was built), Simulator window option,
  a Mac without simslim (simctl path is covered by code only), a Mac without adb (panel with iOS only).
- Committed as `3c1780f`.

### iOS simulators — slice 2: live screen (`opencode-android-app-254`)

- **Tool choice (measured, user asked for the lowest latency; both installed with their OK):** AXe
  2.0.4 streams only JPEG for simulators (H.264 is physical-device only): ~19 fps, 58 KB/frame at scale
  0.5 even on a static screen (~1.1 MB/s). idb-companion 1.7.8 H.264 via the Python client works on
  Xcode 27: static screen ~0–40 KB/s. Same trigger, both streams at once: the change reached idb's stream
  220 / 490 ms after the trigger, AXe's 668 / 595 ms. Taps as CLI processes: `axe tap` 0.4 s, `idb ui tap`
  0.25 s. Chosen: talk gRPC to `idb_companion` from the helper (no Python, no CLI per event) — persistent
  `hid` stream for touches, `video_stream` for H.264. AXe and the scratch Python venv aren't used.
- **Helper `simscreen.ts`:** `findIdbCompanion` (`OC_HELPER_IDB_COMPANION` for tests) → feature
  `simscreen`. `SimScreenSession` (same interface as `ScreenSession`, chosen in `screen.start` for a
  UDID, shares `screensBySerial`): spawns `idb_companion --udid … --grpc-domain-sock <tmp>.sock
  --terminate-offline true`, waits for the socket, `describe` → points + pixels, `video_stream`
  H.264 (scale = maxSize / longest side → 368×800 for an iPhone 17, avg_bitrate = bitRate), `hid` stream.
  Each gRPC payload is exactly one access unit (checked: first = SPS, PPS, IDR; then single slices), so
  `AccessUnitPacker` emits config (SPS + PPS when changed) + frame/key frame — the app's H264Decoder is
  unchanged. Touch: one finger (first pointer), down/move = `press DOWN`, up = `press UP`, in points.
  Keys: home = HOME; recents = HOME twice (a bottom-edge swipe over HID only scrolled the app — tried
  slow and fast); back = drag in from the left edge (works in navigation stacks); menu = shake. If the
  companion dies while starting, its exit code + last stderr line is the error (not "Screen stopped").
  Deps added, pinned: `@grpc/grpc-js` 1.14.7, `@grpc/proto-loader` 0.8.1; `helper/proto/idb.proto` is
  the trimmed MIT proto (describe, hid, video_stream).
- **App:** `ScreenController.available` = `screen` or `simscreen`; `supports(serial)` picks the right
  feature per device; the Screen tab streams simulators; buttons' descriptions say Back (edge swipe) /
  App switcher / Dev menu (shake) for iOS; missing-tool messages name scrcpy or idb-companion.
- **Tests:** helper 10/10 — new `AccessUnitPacker` unit test (config once, IDR → kind 3, slice → 2,
  repeated SPS/PPS not re-sent); the iOS e2e test runs a stand-in companion that exits 3 and checks the
  error carries its reason; `simscreen` advertised.
- **Verified on the Mac** (loopback helper, throwaway slim simulator "OC Screen Test"): stream 368×800,
  1 config + 2 key frames + 166 frames ≈ 290 KB in 6 s; tap opened Settings, drag scrolled it, Home,
  app switcher (double Home), Back out of General; `idb_companion` gone after `screen.stop`.
- **Verified on the physical phone** (vivo I2219, release build, helper restarted by request on the
  Tailscale IP): picked "OC Screen Test · iOS · slim · 3.3 GB" → Screen showed Settings live; tapping
  General on the phone opened it, Back returned, a swipe on the stream scrolled the list, Home and the
  app switcher worked; Stop → companion gone on the Mac, Show again → new companion, closing the sheet
  → gone.
- **Not verified:** the shake → React Native dev menu (no RN app running on the simulator during the
  phone test), rotation, iPad simulators, streaming over 4G (Wi-Fi + Tailscale only), the ≥ 1000 dp
  right column with a simulator.

### UI/UX pass 1 (whole app, after Phase 2)

Asked: "make the UI UX good, functional and pretty" (whole app). Audit on the phone first, then:
- **Bug found by the audit (functional):** on opencode 2.x, any file bigger than one network packet
  failed to open ("index.tsx: Read failed") from the tree *and* Recent; `app.json` (1 KB) opened. Cause:
  `fsRead` is `@Streaming`, so `ResponseBody.bytes()` ran on the caller's (main) thread →
  `NetworkOnMainThreadException` (no message) once the body didn't arrive with the headers. A JVM test
  can't see it (no StrictMode). Fix: `OpenCodeApi.readBody` reads on `Dispatchers.IO` (editor reads and
  the read-only viewer); a message-less exception now reports its type ("Read failed: <Type>").
- **Design system** `ui/common/Ui.kt`: `EmptyState` (tinted icon, title, help, action), `Segmented`
  (panel tabs / filters, with count or dot badges), `StatusPill`, `SectionHeader`, `OcCard` (12 dp radius,
  1 dp border), `Banner` (dismissible error/info). 16 dp gutter, 8 dp control radius.
- **Navigation:** Terminal and Settings were pushed pages (back arrow, bottom bar gone) although the
  bar looked like tabs. Now all four are tabs: Sessions is the root, switching replaces the current tab
  (`popUpTo(sessions) { saveState }`, `restoreState`), crossfade between tabs (slide for everything
  else), Back from any tab → Sessions. Settings from the server list keeps its back arrow (route flag
  `tab`, explicit because a server's id can be the empty string — servers saved by older versions).
  A live terminal takes the whole screen; its back arrow / the back gesture return to the list.
- **Theme:** Material's default purple containers (selected segmented buttons, tonal buttons) replaced
  by the accent (`secondaryContainer = accentSoft`); status / navigation bar icons follow the app theme
  (they were white on white in light mode).
- **Screens:** Sessions — bordered cards, time top-right, one quiet meta line (Working/Retrying/Shared
  pills, +/− in green/red, compact tokens "12k tok", cost), redundant folder path dropped (the list is
  per folder), proper empty states, error as a banner. Chat — one composer card (text, then `/`, attach,
  agent/model/variant pills, round Send that's filled only when there's something to send), user bubble
  with a tail corner, assistant byline "• agent · model" without the provider prefix, quiet "Diff".
  Terminal — empty state, cards with Running pill and `~`-shortened cwd. Settings — section headers,
  bordered cards, Mac helper "Live" pill + feature chips in words instead of "pair, lsp, …". Editor —
  Save is filled only with unsaved changes, else a quiet "✓ Saved". Android/iOS panel and Metro —
  segmented tabs/filters (Problems count badge), device picker as a pill, Run / Start as the primary
  button, Stop in red, banners.
- **Checked on the phone** (vivo I2219, release build), dark and light: all four tabs + back,
  Sessions, Chat, Terminal empty state, Settings, Code → Android panel, Metro panel; the user's theme was
  put back to Dark afterwards. Unit tests pass.
- **Not done yet (next pass):** server list, Files list rows, Diff screen, read-only viewer, editor tab
  strip, chat tool/reasoning cards, permission/question sheets, tablet two-pane layouts.

### UI/UX pass 2 (`opencode-android-app-2iv`)

- **Server list:** cards with a computer tile, name + address (no scheme), whole card connects, ⋮ for
  Edit / Remove; Remove now asks first (it deleted the server on one tap); empty state for a fresh install.
- **Chat:** tool calls are compact rows — tool icon (shell, edit, read, search, web, task, todo),
  tool name + subject (the tool's title, else the file path's last three segments / command / pattern
  from its input), spinner / ✓ / ⚠ — tap to expand Input and Output code blocks; failures keep a red
  border and show the error. Reasoning is a "💡 Thinking" row that expands into text with a rule. The
  "step / step finished" dividers are gone.
- **Permission sheet:** shield icon, "opencode wants permission" + what, the command in a code block,
  **Allow once** as the full-width primary button, Always allow (tonal) / Deny (outlined, red).
- **Files:** shared section headers, file icons tinted by type (code, data, styles, images).
- **Diff:** loader, empty state ("No changes in this session" ✓), file headers with the directory muted
  and the file name bright, +/− counts, › when it opens in the editor.
- **Editor:** the active tab has an accent underline.
- **Checked on the phone** (dark): server list, Files, chat tool rows and Thinking (in a session from
  another project folder — viewed only, folder switched back to test-expo), Diff empty state, editor tabs.
  The permission sheet wasn't triggered (it would need opencode to ask for a real action).
- **Then (same bead):**
  - **Question sheet:** same layout as the permission sheet (blue ? icon, "+N more" pill). Answers are
    bordered rows that turn accent when picked. The free-text field is rounded. **Send answer** is the
    full-width primary button and Dismiss is quiet.
  - **Read-only viewer:**
    - the title is the file name, with its folder underneath;
    - a strip shows a language pill, the line count and "Read only"; Markdown files also get a
      preview/source toggle there (Compose `MarkdownText`, capped at 760 dp; relative images stay links);
    - code sits on the page background; the target line gets an accent tint and a bright number;
    - loading, error ("Try again") and binary files use the shared empty state.
  - **Light mode:** the syntax highlighter (viewer and chat code blocks) used dark-theme colors only,
    which washed out on white. It now has GitHub-light tones when the theme is light.
  - **Checked on the phone in light mode:** server list, sessions, chat, viewer, Diff empty state.
    Dark was restored afterwards. The question sheet wasn't triggered, because it needs a model to ask a
    real question.
- **Tablet layouts** were followed up in `opencode-android-app-895` (see "Tablet layouts" below).

### UI/UX redesign foundation (`opencode-android-app-5pm.1.1`)

Foundation of the prototype redesign (`docs/ui-ux-prototype.html`); Wave 1 feature beads build on it.
- **Tokens** `ui/theme/Tokens.kt`: 4/8 dp rhythm, 48 dp touch targets, 82 dp rail, 760 dp readable
  width, 720 dp chat measure, breakpoints 720/1000/1200 dp. `OcColors` gained
  `borderSoft`/`control`/`faint`/`onAccent`/`scrim`/`focusRing`; the light palette's orange, faint and
  line-number tones were darkened to clear 4.5:1. `OcType` roles set line heights (dynamic type safe).
  `LocalReducedMotion` folds the system "remove animations" scale to 0 ms.
- **Shared primitives** (`ui/common`): 48 dp bottom bar / 82 dp rail with `Role.Tab` + selected state,
  `SearchField` (3:1 control boundary), `Segmented` (48 dp, radio group), `Banner` (live region, named
  action and close), `EmptyState`, `OcCard`, `StatusPill`, `SectionHeader`, `MutedLabel`, `OcSheet`,
  `ToastHost`/`Toaster`, `OcIconButton` + focus ring, and `SplitPane` nudge/custom accessibility
  actions. `AppBottomBar`/`AppNavRail` pad their own system bars.
- **Adaptive shell** (`ui/shell`): `ShellProvider` measures the real window content (not
  `Configuration`) and provides `LocalShellInfo`; `AppShell` draws the rail and publishes
  `LocalNavRail`. Routes moved to `Routes.kt` with `RouteContract.tabFor`/`tabRoute`. App-level slots
  (`AppSlots`: connection, offline, update, prompts, toaster) are installed by `ProvideAppSlots`;
  `MainActivity` only wires them, so feature screens never edit it.
- **Tests:** JVM contrast/rhythm (`TokensTest`), shell sizes (`ShellInfoTest`), routes (`RoutesTest`),
  pane math (`PaneStateTest`), toaster (`ToasterTest`); Compose UI at 390/800/1200 dp + light/dark in
  `androidTest` (`./gradlew :app:connectedDebugAndroidTest`; API 37 emulators need Espresso 3.7+).
  Screenshots: `docs/ui-redesign-screens/`.
- **Found while verifying:** at fontScale 1.5 the Sessions FAB overlaps its empty-state button
  (sessions workstream `.1.3`). Shell checked at 411 dp phone and 960/1280 dp tablet, light/dark.

### UI/UX redesign integration (`opencode-android-app-5pm.7`)

All workstreams (`.1.2` servers, `.1.3` sessions, `.2.1`/`.2.2` chat, `.3.1`/`.3.2` editor/files,
`.4` diff/Git, `.5.1` terminal, `.5.2` helper, `.5.3` settings, `.6` offline) are merged into
`feat/ui-ux-redesign`; 296 unit tests, 0 failures (5 opt-in live tests skipped), helper `npm test`
green.
- **Route/entry glue:** `Routes.GIT` (`git/{serverId}?path=<file>`) → `GitScreen`; the read-only
  viewer has a **View changes** action; the Code tab's phone tree is `FilesScreen(compact = true)`
  (`ProjectFileTree`), with an explicit **Edit** action on the Files route; the Code bottom panel
  uses the published `TerminalPanel` and `GitPane`; the editor's Changes sheet uses `GitPane`; chat
  now invokes the `.2.2` `ChatSlots.sessionStatus`/`sessionSheet` extras; the app update prompt uses
  `.6`'s `UpdateDialog` (retryable failures).
- **Bugs found by device QA and fixed:** `Segmented` children used `fillMaxHeight()`, so any
  segmented control inside a full-height column (Diff/Git tabs) stretched to the whole screen — the
  track now sizes to its 48 dp row (covered by `ShellUiTest.segmentedControlKeepsOneRowHeight`). The
  Code phone route was still rendering the standalone Files browser; it now uses the compact
  `ProjectFileTree` (search/recent/files/expand, upload and file actions). **Fresh-install crash:**
  `AppViewModel.init` ran before the `.6` notification state fields initialized; `Main.immediate`
  could write `_notificationReadiness` (null) before the constructor finished. The init block now
  lives after those properties. Found by a clean install at fontScale 2.0.
- **fontScale 2.0** checked on Servers (fresh install): text reflows/wraps, no clipping crash; 1.5
  checked across Sessions/Code/Settings.
- **Spacing convention:** all `padding`/`spacedBy`/`Spacer` values in `ui/**` normalized to the
  2/4/6/8/12/16/24 scale (56 only for icon alignment). This also caught two phone Code bugs: the
  compact tree's early return dropped the bottom navigation, and its header drew under the status
  bar (Metro/Android icons weren't tappable). Both fixed and re-verified on the physical phone.
- **Physical phone (vivo I2219, Android 16/API 36, release build)** against a temp opencode 2.4.5
  server and the Mac helper: add/test/switch server, project selector (custom path), new session +
  streaming reply, grouped turn/byline/usage, Code tree → editor edit/save (verified on disk), terminal
  PTY (`pwd`), helper pairing (real Mac dialog), **TypeScript LSP ready** on a TS file, Metro panel
  (correct "no package.json" state), adb device `I2219 · Wi-Fi` + logcat stream, screen guard for the
  phone you're holding. Test server/project and pairing were removed afterwards; the user's `mac`
  server and repo folder were restored. Live Metro bundling/Android build-run needed an RN project;
  iOS live screen needed a booted simulator (helper advertises `ios`).
- **Helper search cancel race fixed** (found by a flaky `npm test`): a cancel that arrived before
  the rg/git-grep/grep child was registered was lost. Tokens are now remembered and the next spawned
  engine is killed immediately; the test waits for the fake engine to start instead of sleeping.
  `npm test` 22/22 stable across 3 runs.
- **Device matrix checked** (opencode 2.4.5 live, `make serve` on :4199): 411×914 phone, 960×600,
  800×600, 1280×800 tablet, 914×411 landscape phone; light/dark; fontScale 1.5 on tablet. Screens:
  Servers (add/test/live), Sessions + project/branch context, Chat grouping/tool activity/composer/
  session sheet, Code tree/editor/status/key row, bottom Terminal + Git panels, Diff (phone + tablet,
  Changes/Git tabs), Settings, offline banner + saved-copy note (server stopped, then reconnected),
  helper-required device column at 1280 dp. No crashes; TalkBack selected state observed on the rail.
  Screenshots in `docs/ui-redesign-screens/`.
- **Still manual/deferred:** permission/question sheets were not triggered live (need a model to
  ask); notifications/FGS/update install, real helper pairing/LSP/Metro/adb/iOS, 1.x live server,
  file upload/download and destructive Git discard flows remain device checks for the next pass.
  Stale chat error banners stay until Retry/dismiss after an offline reconnect (minor).
- **Post-integration fixes (v0.1.67):** removed the duplicate `Working` pill (totals strip +
  status slot); tablet user bubbles now right-align inside the 720 dp measure (the inner column
  shrank to the bubble width and was centered) with `ChatLayoutUiTest`; status refreshes clear a
  stale optimistic queue so `Cancel queued` disappears after an idle turn (unit test); helper
  header icons use `textSecondary` instead of black; Code tree text matches the Files browser
  (14 sp); spacing normalized to 2/4/6/8/12/16/24 (symmetric session-card and composer padding,
  blue send); real-phone helper QA (pairing, LSP, adb/logcat, Metro state, terminal, save).
- **v0.1.68:** the tablet explorer pane no longer applies a second status-bar inset under the
  already-inset Code header (the phone still applies its own).
- **Status strip:** the session badges (Working/Retrying/Shared/Reverted) share the totals row and
  are pinned to its right edge instead of occupying a second row under it (`ChatLayoutUiTest`
  checks same-row + right alignment).

### Code editor redesign (`opencode-android-app-5pm.3.1`)

- **Phone editor** (pushed route) has at most four chrome rows around the document: project top bar
  (back, project + server/live, search, save, preview, actions), tabs, branch · language · Ln/Col ·
  Saved, and the key row. The old duplicated path bar is gone. Tabs show an orange dot while dirty
  and a green check when saved; the overflow is a bottom sheet. The key row stays visible while a
  file is open (hidden for the Markdown overlay and the read-only fallback).
- **Wide Code** is header + one tab/status strip: project button (opens a project sheet with server
  default + known worktrees, guarded against unsaved tabs), server/live at ≥ 1000 dp, branch chip
  (opens Git), Go-to-file pill (≥ 1000 dp, else a search icon), save, preview, tree/panel/device
  toggles and the actions dropdown. The bottom panel starts closed; its strip keeps 48 dp targets and
  a Ctrl+backtick hint. Pane sizes/hide state still come from `SplitPane`.
- **Markdown preview:** the editor surface is Compose `movableContentOf`, so opening the preview
  (split ≥ 720 dp of editor pane, overlay on phones) moves the same WebView instead of rebuilding it;
  undo history, IME state and per-tab CodeMirror state survive.
- **LSP states:** a `Banner` explains helper-required (`Retry` re-runs `helper.refresh` + a fresh
  relay), initializing and failed sessions; TS/JS tabs show a green/amber/red LSP dot. The actions
  menu exposes go-to-definition, references, project-wide rename, signature help, format and
  problems. No helper → no crash; LSP actions report why in a notice.
- **Comments:** `EditorLanguage.comment` mirrors CodeMirror's tokens (TS/JS/Kotlin `//` + block,
  YAML/.env `#`, CSS block, XML/Markdown `<!-- -->`); JSON/plain get a notice instead of a silent
  no-op (from the key row and from `Mod-/` in `editor.ts`). `Ask agent` clamps a selection that ends
  at column 0 to the previous line.
- **Tests:** `EditorLanguageTest` (detection + comment tokens), `EditorStatusTest` (status text,
  branch label), `EditorSaveTest` (SHA-256 vectors, conflict diff with a deleted Mac copy).

### Files, viewer, previews & transfers (`opencode-android-app-5pm.3.2`)

- **Published tree API:** `ui/files/ProjectFileTree.kt` — `ProjectFileTree(appVm, serverId, dir,
  onOpenDir, onOpenFile(path, line), onViewReadOnly?, onEditFile?, selectedPath?, recentFiles?,
  title?, actions?)`. It loads folders on demand from `/file` (1.x) or `/api/fs/list` (2.x), expands
  and collapses in place, keeps folder expansion + hidden choice across rotation, has a fuzzy file
  filter (`/find/file`/`/api/fs/find`, 200 cap) and row menus for open/edit/read-only/new
  file/new folder/rename/delete. `FilesScreen(compact = true)` renders it, so the wide Code tab gets
  the tree without editing `ui/editor/**`; the phone Code tab and the Files route keep the
  drill-down browser.
- **Folder browser (`ui/files/FilesScreen.kt`):** clickable breadcrumb, folders/files + Recent,
  grouped search (Files = fuzzy; Content = helper grep), upload/download, hidden dotfiles toggle
  (off by default), and new/rename/delete dialogs with inline name validation and delete confirmation.
  Upload is multi-pick, confirms only actual overwrites, reports each failure, and is shared with the
  tree through `ui/files/FileUploads.kt` (16 MB/file cap, progress + cancel, exact bytes).
- **Create/rename/delete (`data/net/FileOps.kt`):** opencode has no route for these on 1.x or 2.x, so
  `FileOps` runs one-shot PTY scripts (`mkdir -p`, `: >`, `mv`, `rm -rf`) after
  `EditorFiles.resolve` + `FileOpsScripts` name checks (`..`, `/`, `\`, NUL/CR/LF, 255 chars). Rename
  refuses an existing target; delete for a folder is recursive after the dialog's explicit warning.
- **Search caps:** files 200 (client + `find/file` limit); content 500 matches / 200 files / 8 MB /
  15 s, enforced by the helper and mirrored by `FileSearchModel` and the client timeout. A 2.x
  server without a ready helper shows the helper-required state (never "No results"); 1.x still
  falls back to server `find`. `FileSearchModel` groups files by folder (root first) and content by
  path, drops blanks/duplicates and is unit-tested.
- **Viewer (`ui/file/FileViewerScreen.kt`):** syntax-highlighted source with line target, font-size
  controls bound to the device-wide editor size (A−/A+, 10–24 sp), save-to-Downloads (exact bytes;
  V2 streams to SAF with no 16 MB cap), share, Read-only pill and source/preview toggles. `PreviewPolicy` decides Markdown/HTML/
  image; `ImagePreview` reads bytes through `FileWriter`, downsamples to 24 MP and reports cap/decode
  errors. HTML keeps the sandbox: no JS bridge, only `preview.local` assets from the project
  (8 MB/asset, 10 s), external links to the browser, fullscreen with Back to exit. Markdown uses the
  shared 760 dp renderer (headings/lists/tables/quotes/rules/links/code, images stay links).
- **Tests:** `FileOpsScriptsTest` (names, traversal, quoted scripts/markers), `FileSearchModelTest`
  (dedupe/caps/grouping/hidden), `PreviewPolicyTest` (kinds, caps, downsample), plus new absolute-path
  cases in `HtmlPreviewAssetsTest`; existing `EditorFilesTest`, `FileTransferTest` and the opt-in
  `FileWriterIntegrationTest` stay green.

### Latency and data (`opencode-android-app-859`)

Measured first: on opencode 2.x the chat re-fetched the newest 50 messages after every pause in a
reply. That was 32–38 KB gzipped for normal sessions and 527 KB for a large one (1.1 MB raw), so a turn
with about 20 tool calls could use about 10 MB. Text only showed up at the pauses.

- **Live 2.x streaming:** `data/net/V2LiveEvents.kt` turns the 2.x events into the patches the chat
  already applies.
  - `inbox.enqueued` becomes the user message, using the stored id.
  - `step.started` / `step.ended` become the assistant message (model, then tokens, cost and finish).
  - `text.*` / `reasoning.*` become a live part that grows with each delta.
  - `tool.input.started` / `called` / `success` / `failed` become the tool part, with the call id as
    its id.
  - Counters and markers are ignored. Anything else still maps as before.
  - Captured from a real 2.3.2 run; `V2LiveEventsTest` replays that sequence.
- **One reconciling fetch per turn** (on `session.idle`), not one per burst.
  - Patching: a delta for a part the app doesn't have yet keeps that part's id. Before this fix it got
    an empty id. Reasoning deltas now append too.
- **Tail refresh:**
  - After the first full page, a refresh fetches only the newest messages: at least 6, more if live
    parts need covering. It merges them in.
  - If that tail doesn't overlap what's already loaded (the stream was down for a while), it falls
    back to a full page.
  - Reconnecting (`server.connected`) always fetches a full page.
  - The status, session and todo requests run in parallel with it: one round trip instead of four in
    a row.
- **Screen data saver:** on a metered network (mobile data, a metered hotspot) the live screen
  streams at 600 px, 500 kbps and 20 fps (about 4 MB/min) instead of 800 px, 1.5 Mbps and 30 fps
  (about 11 MB/min). A "Data saver" tag shows on the picture. Works for Android devices and iOS
  simulators.
- **Tailscale relay:**
  - `tailscale ping` to the phone went via DERP (Singapore, 34–87 ms) with no direct connection.
  - `tailscale netcheck` on the Mac: `MappingVariesByDestIP: true` (a "hard" NAT) and no port
    mapping (no UPnP / NAT-PMP / PCP on the router).
  - With the phone on mobile data (carrier NAT), a direct path can't be set up, so traffic goes
    through the relay.
  - Fixes on the user's side: turn on UPnP or NAT-PMP on the router, or have the phone on the same
    Wi-Fi.
- **Chat follow fix (found on the phone):** the chat scrolled to the *top* of the last message and only
  re-scrolled when a new part appeared, so a long streaming reply sat on its first lines behind the
  "scroll to bottom" button. Now "at the bottom" means the list can't scroll further, following scrolls
  to the very end (including the "working" row), and it re-follows as streamed text grows (about every
  120 characters). The jump button and sending use the same scroll-to-end.
- **Checked:**
  - unit tests (27 run, 3 integration tests skipped as usual);
  - release build;
  - event shapes from a real prompt in a throwaway folder.
  - **On the phone** (opencode 2.3.2, throwaway folder, a byte-counting proxy between the app and
    opencode):
    - The user message, a tool card (read → ✓) and step usage appeared live.
    - With DeepSeek V4.1 Flash, text streamed in during the reply (about 70 events over 11 s), and the
      chat followed it after the fix.
    - Gemini 4 Neon sends its answer in one burst after about 40 s of silent thinking, so there's
      nothing to stream there.
    - Traffic: no message downloads during a reply; one fetch when it ends, 2–28 KB. The old code
      downloaded a 50-message page after every pause.
  - **Screen data saver, checked on the phone on mobile data:** the app reached the helper over
    Tailscale and mirrored the phone itself. The "Data saver" tag showed, and scrcpy on the phone ran
    with `max_size=600 max_fps=20 video_bit_rate=500000`.
  - **Fixed while there:** the overlay's "Show screen" / "Retry" button didn't respond. The
    touch-forwarding layer consumed every tap even with no stream running. Now it only takes
    touches while the stream is live.

### Offline reading + connection diagnosis (`opencode-android-app-4y8`)

For using the phone with the Mac left at home.

- **Why it's offline:** `data/net/ConnectionDoctor.kt` runs when the 30 s health check fails.
  - Checks, in order:
    1. Does the phone have a network?
    2. Is a VPN up, for a Tailscale address (100.64/10, `*.ts.net`, fd7a:115c:a1e0::/48)?
    3. Did the server answer with a 401?
    4. A bare TCP connect to the server's port.
  - What the TCP result means:
    - **refused** → the Mac is up but opencode isn't running;
    - **timeout or no route** → the Mac is asleep, off, or off Tailscale;
    - **name didn't resolve** → MagicDNS or address problem;
    - **open but the health check failed** → something else is on that port.
  - `ConnectionState.diagnosis` carries the result. `OfflineBanner` shows it on Sessions and Chat, and
    the connection chip's dialog shows it too.
  - "Open Tailscale" uses a `<queries>` entry for `com.tailscale.ipn`.
  - Re-checks: every 15 s while offline (30 s when online), and 1.5 s after any network change
    (`registerDefaultNetworkCallback`).
- **Saved copies:**
  - Sessions and messages were already cached. Added: diffs (`diff:`), folder listings (`ls:`) and
    files (`file:`, text up to 400 KB).
  - The editor saves what it opens under the viewer's key. If a file can't be fetched — a network
    failure, not a 404 — the read-only viewer opens the saved copy.
  - Each fallback screen says "showing the copy saved N ago · tap to retry".
  - The offline chat takes its title from the saved session list.
  - The cache drops entries older than 30 days, never the outbox.
- **Outbox** (`data/cache/Outbox.kt`, on disk under the `outbox` key):
  - A plain text prompt is queued when sending would fail: the app is already offline, or the send
    fails to reach the server. Commands and attachments still need the server.
  - It shows under the conversation as "Waiting to send", with Cancel.
  - It's flushed in order when the health check passes or the chat's stream reconnects.
  - A network failure stops the flush. A refusal from the server marks that prompt "Couldn't send"
    (Retry / Delete), and it's never resent automatically.
- **Checked on the phone** (mobile data, throwaway folder `/tmp/opcd-offline`, opencode stopped on the
  Mac with `opencode service stop`):
  - The banner said "opencode isn't running", with the fix.
  - The session list, chat, folder listing and README (closed tab → read-only saved copy) all stayed
    readable.
  - A prompt sent while down showed "Waiting to send" and survived an app restart.
  - After `opencode service start`, the app went Live within about 10 s, the prompt went out once, and
    the reply came back.
  - Not tried on the phone: Tailscale off, and Mac asleep (that would have stopped this session). The
    address classification is unit-tested (`ConnectionDoctorTest`).
- **Fixed during testing:** on a phone, an offline file opened to a blank "No file open" screen. Only the
  tablet layout acted on the saved-copy flag. The phone's editor screen now does too.
  - This first looked like a "re-tapping a closed file doesn't reopen it" bug. Re-checked online:
    open → close the tab → tap again reopens it fine.

### Phase 2 design notes

opencode gives the app files, PTYs and sessions, but no code intelligence and no Android/React Native
dev loop. A small companion daemon on the Mac would add those; the app keeps talking to opencode for
everything else and only lights up helper features when the helper answers. Tracked in bd as epic
`opencode-android-app-tuc` (+ `.1`–`.5`).

- **Process:** one long-running daemon (Node or Kotlin — decide when building; Node fits tsserver /
  Metro / Prettier best), installed as a login item, listening only on the Tailscale interface
  (`tailscale ip -4` / MagicDNS name). One WebSocket for RPC + streams, JSON-RPC-style messages; binary
  frames for video.
- **Discovery + pairing (`tuc.1`):** the app looks for `http://<mac>.ts.net:<port>/helper/info` for the
  active server's host (same Mac as opencode). First connect shows a 4-digit code on the Mac (macOS
  notification + terminal); confirming it issues a device token stored in `ServerStore`, sent as
  `Authorization: Bearer`. Tokens are revocable from the helper.
- **Language server (`tuc.2`):** the helper runs `typescript-language-server` (tsserver) against the
  real project and `node_modules`, and bridges LSP over the socket. The editor gets an LSP client
  extension (`@codemirror/autocomplete` sources + `@codemirror/lint` diagnostics + go-to-definition +
  rename) in the same bundle; the popup uses the `popup`/`popupBorder` roles. Format/lint on save:
  Prettier/ESLint run by the helper *before* the save is written, returning the formatted text.
  Saving stays on `FileWriter` (or moves to the helper when present: atomic, faster).
- **Metro (`tuc.3`):** start/stop/reload (`r` / `/reload` on the Metro port), logs streamed into a
  **Metro** tab of the bottom panel; red-box errors surfaced as notifications.
- **adb (`tuc.4`):** build + install (`./gradlew installDebug` / `npx react-native run-android`),
  wireless pairing of the phone itself (`adb pair` / `adb connect <phone-tailscale-ip>`), a **Logcat**
  tab with filters.
- **Emulator screen (`tuc.5`):** fills the reserved 300 dp right slot (≥ 1000 dp) and the landscape
  split: the emulator's gRPC/WebRTC stream (`-grpc` + `emulator_controller`), or scrcpy-server as a
  fallback, decoded in a `SurfaceView`; taps/swipes mapped back as touch events; Back/Home/rotate/
  shake (dev menu)/screenshot toolbar.
- **App integration:** `HelperClient` in `data/net`, `HelperState` in `AppViewModel` (absent / pairing
  / ready); Metro/Logcat tabs and the emulator pane render only when ready.

## Features done

Incremental SSE part patching · adaptive power-aware polling (3s busy / 15s fg / 60s bg) · todos
panel · agent+model switcher + reasoning-variant chip (per session, last pick = default for new sessions; scrollable chip row, short model name) · slash commands (`/command`) · copy message ·
session status dots · rename session · per-message model/tokens/ctx/$ · session totals · queued
indicator · per-message diff · project search (`/find`, `/find/file`) · offline cache (Room) ·
notifications (foreground service toggle) · mDNS scan + Tailscale remote field · **redesigned folder
picker** (tappable folder card + scrollable sheet, filter when the project list grows, active-folder
checkmark, server-default + custom-path entries, no stale-session flash on switch) ·
message pagination (load-older on scroll + pull-to-refresh) · in-app permission prompts
(Allow once / Always / Deny) · image + file attachments from the phone (multi-select picker; rendered
inline; tap an image for fullscreen pinch-zoom; V2 user `files` attachments are mapped back on load) · **per-session Media
gallery** (top-bar count → grid → swipe pager; includes agent/tool screenshots, which also render as
thumbnails inside tool cards — V2 `state.content` file blocks mapped to `attachments`) ·
agent questions in-app (single/multi-select + custom text, answer or dismiss) ·
in-app update check (launch-time prompt → download → install APK) · session actions (fork / revert /
unrevert / delete message, from long-press menus) · share/unshare session links · sessions search +
server switcher · clickable links in chat · file viewer line numbers + jump-to-line + per-line
LazyColumn virtualization · code blocks with copy button · sticky diff headers · scroll-to-bottom FAB ·
relative timestamps · empty states · SSE-liveness battery saving · system/dark/light theme toggle
(`OcTheme.colors`) · markdown tables + ordered/nested lists + headings, quotes, rules and
`[links](…)` · markdown preview in the file viewer and beside the editor (live, resizable) · sandboxed
HTML preview with fullscreen · summarize session ·
retry failed send + cancel queued · WorkManager notification fallback (FGS 6h cap) ·
home-screen status widget · two-pane layout on wide screens (≥720dp) · shared motion tokens ·
standard Android push/pop navigation transitions (`NavHost` slide-in-from-right / slide-out on pop,
240ms `Motion.MEDIUM`; replaces navigation-compose's default cross-fade) ·
Material 3 pass: full color-role set (surfaceContainer*, inverse, outlineVariant) so M3 components
match the custom palette, Settings screen (Appearance / Notifications / OpenCode Go / About / Security),
bottom `NavigationBar` on Sessions, `ListItem` rows, Extended FABs, chat overflow menu,
consistent `TopAppBar` colors. Markdown / code blocks / diffs stay custom-rendered ·
**in-app terminal** (full PTY + ANSI/xterm emulator, bottom-nav item; paste from clipboard +
long-press to copy visible screen / whole scrollback) ·
**OpenCode Go plan usage** in Settings (5h/weekly/monthly bars, refresh + auto-refresh, masked key
with show/hide) · shortened project paths (`…/parent/folder` in rows, header, folder bar) ·
**connection status chip** in the Sessions + Chat app bars (green Live / amber Checking… / red
Offline; tap for version + latency + recheck). `AppViewModel.connection` polls `/global/health`
every 30 s and on server switch (probe client is cached per server as `probe-<id>`) — health-based,
not SSE-liveness. ·
chat viewport is no longer yanked while reading old messages (follow-tail only when parked at the
bottom; sending always snaps to the latest turn) ·
**New session opens it immediately** (`createSession()` returns the created id → `onChat`, so the
FAB / empty-state button navigates straight into the chat; two-pane selects it in place) ·
**SSE events are session-filtered** (`ChatViewModel.isOwnSession` checks `sessionID` on
`message.updated`/`message.part.updated`/`message.removed`/`message.part.removed`/`session.status`/
`session.idle`/`todo.updated` before patching). Fixes chat glitching when a folder holds several
sessions — foreign-session events used to bleed into the open chat. ·
**deleted sessions land back on the start state** (`opencode-android-app-3yf`): a 404 from the
messages page sets `sessionMissing`, clears the error and stops polling; the Code chat dock resets to
**New session**, wide Sessions clears the selection and the pushed chat route pops back, instead of
showing `Load messages: HTTP 404 Not Found`. Verified create → delete → start state against a 2.x
server on the emulator (wide Sessions) ·
**git branch bar** on the Sessions screen (current branch from `/vcs`; tap to list local branches,
switch, or create one — git runs server-side through a one-shot PTY, see integration fact 17) ·
**code editor (Phase 1)**: Code tab (tree + recent files), CodeMirror 6 editor with tabs, dirty dots,
undo per tab, 10 languages (incl. Dotenv `#` comments) + plain, search/replace, go to line, soft wrap, coding key row, hardware
shortcuts (Ctrl+S/P/F/G, Ctrl+/, Ctrl+D select next occurrence, Ctrl+Alt+↑/↓ add cursor), Tab/Shift+Tab,
multi-cursor key row (`//`, `⇡`, `⇣`, `Sel+`), Go-to-file palette, hash-verified saves (native 2.2
route or atomic PTY writer), conflict prompt (Reload/Overwrite/Show diff), unsaved-changes guards,
tablet/landscape IDE layout (tree │ editor │ Terminal/Git panel, emulator slot), git branch + N changed,
Changes sheet with diffs, Commit (see "Code editor (Phase 1)") ·
**Code chat dock toggle** (`ServerStore.codeChatDock`, off by default): Settings → Appearance →
"Agent chat in Code" enables the right-side chat dock (≥1000 dp) / **Chat** bottom tab (720–999 dp).
The Code header toggle uses a right-sidebar icon, and Ask agent opens the session chat when the dock
is off.

**Physical keyboard support** (tablet/phone, `opencode-android-app-10s`): activity-level
`ShortcutHost` (`OnAppShortcut`), Ctrl+1–4 / Ctrl+Tab tab switching, F1 / Ctrl+Shift+/ cheat sheet,
Sessions Ctrl+F/N/R, Chat Ctrl+Enter + Esc, Files Ctrl+F, Tab/Shift+Tab + arrow focus trails with
visible rings on every control, native terminal control bytes/arrows/F-keys + keyboard auto-focus,
`Tab shortcuts` setting (see "Keyboard support" below).

## Gotchas

- **Keyboard focus on the tab strip:** Compose keeps focus on the rail item when a tab switch only
  changes `selected`; calling `FocusManager.clearFocus()` during `dispatchKeyEvent` did **not** clear
  it (the target survives and focus restoration brings it back). `TabFocus` (in `AppBottomBar.kt`)
  registers each tab's `FocusRequester`, tracks whether the tab strip actually had focus, and the
  global shortcut handler requests the newly selected tab after two frames. Don't move focus to a tab
  when the editor/terminal had it. Also skip F1 on the Terminal tab so shell F-keys reach the PTY.
- **Native terminal Backspace:** generate `\u007f` in `TerminalKeys` only when the hidden field is
  empty; otherwise the text field's own deletion already reports the removed char and the sequence
  would be sent twice. xterm handles its own keys.
- **Soft IME with a physical keyboard:** Android's "Show virtual keyboard" setting decides this for
  text fields and WebViews. The app focuses the terminal without asking for the IME, but cannot stop
  the system from opening it; the F1/Ctrl+Shift+/ cheat sheet and Ctrl+1–4 do not reach the activity
  while the IME window has the keys.
- **Protocol detection** (`OpenCodeApi.detect`) must not fall back to V1 on a *network* error: the
  result is cached per process, so opening the app with Tailscale off pinned a 2.x server to 1.x routes
  and every call parsed the web UI HTML (`Unexpected JSON token … '<'`) until a force-stop. Now the
  IOException propagates and the next call probes again (seen on a real phone, Nov 2026).
- **Code viewer column width must be capped:** Compose packs a `Constraints` size into 31 bits shared by
  both axes (~262k px per fixed dimension), so `Modifier.width(charWidth * longestLine)` threw
  `Can't represent a width of … in Constraints` and killed the app on a minified file (v0.1.79). Past
  `MAX_CODE_COLUMN_PX` the viewer now wraps instead (`codeColumnNeedsWrap`, `FileViewerLayoutTest`).
- **Media pager:** `ImagePager` must freeze its list (`remember { images }`): `rememberPagerState` keeps
  the page count captured at its first composition, while the session's gallery is live (a running turn
  adds tool images, the reconciling refresh replaces messages). A shrinking list left the pager asking
  for a page past the end — `IndexOutOfBoundsException: Index 29 out of bounds for length 29` while
  viewing images during a running session (v0.1.78). Page keys/content now use the frozen list.
- **Chat grouping drops invisible marker messages** (`idle`, 2.x `model-switched` / `agent-switched`),
  so `ChatTurnCache` entries do **not** map 1:1 to messages. The old reuse loop counted messages per
  entry and drifted by the markers, reusing the entry that starts at the boundary and regrouping it
  again → duplicate LazyColumn key `user:<msgid>` → force close on a new 2.x session's first turn
  (reported on v0.1.77). `incremental()` now finds the boundary entry by key and validates that the
  last reused entry ends on the last grouped message before it; `entries()` also drops repeated keys
  as a last-resort guard. Covered by `ChatTurnCacheTest`.
- **Editor:** `git status --porcelain` lines start with a significant space (` M file`) —
  `GitRunner.parse` trims blank lines only; a full `trim()` silently dropped the first change.
- **Editor:** never remove a bottom-panel composable just because the IME is up — typing in the
  terminal or the Commit dialog also raises it, and dropping the panel killed the dialog mid-typing.
  The panel/nav only collapse while CodeMirror itself has focus (`onFocus` bridge) on short screens;
  on wide layouts the key row likewise shows only while the editor is focused, while the phone editor
  keeps it visible (see "Code editor redesign" below).
- **Editor:** `configChanges` now includes `smallestScreenSize|keyboard` — a fold/unfold or attaching a
  hardware keyboard otherwise recreated the Activity (nav reset to Sessions, WebView rebuilt).
- **Editor:** the `EditorViewModel` is scoped to the Activity (`rememberEditorViewModel`) and keyed by
  server + folder, so the Code tab, the editor route and the tablet layout share tabs; switching
  folders gives a fresh set of tabs.

- Prism4j 2.0.0 bundles ONLY: markup, clike, css, javascript, java, kotlin, python, go, c, cpp, csharp,
  dart, swift, sql, json, yaml, markdown, git, groovy. Element is `@PrismBundle(include=…)`.
  `org.jetbrains:annotations-java5` is excluded (classpath dupes).
- Room **must be ≥ 2.8** (2.6 can't read Kotlin 2.2 metadata → kapt crash).
- Release APK signs with the real keystore if `keystore.properties` exists (CI: 4 `ANDROID_SIGNING_*`
  secrets); else falls back to the debug key. Debug-key and real-key APKs can't install over each other
  (uninstall once to switch).
- Chat input bar: targetSdk 36 forces edge-to-edge → `imePadding()` on the Scaffold, else keyboard
  hides the input.
- **Kotlin 2.2.20 IR bug:** `runCatching { SomeObject.method() }` (a top-level `object` referenced
  inside an inline lambda, from a class with a companion) crashes the compiler with
  "Backend Internal error ... Parent of this declaration is not a class: CLASS OBJECT [companion]".
  Hoist the object to a local val or use try/catch instead of `runCatching`. (Hit by
  `StatusWidget.update`; see `ChatViewModel.updateWidget`.)
- **Theme:** UI must use `OcTheme.colors.*` (theme-aware palette from
  `ui/theme/Color.kt` + `LocalOcColors`), not the raw `Color.kt` constants, so light mode works.
  `ThemeMode` (system/dark/light) is persisted in `ServerStore` ("theme_mode").
- **Wide screens:** `WideTwoPane` in `MainActivity` (≥720dp) puts the sessions list beside the chat
  and the file list beside the viewer; narrow keeps the old navigate-to-detail routes.
- **Notifications fallback:** Android 15 caps dataSync FGS at ~6h/day. `NotifyScheduler`
  (WorkManager, 15 min) backs up `SessionWatchService` and also refreshes the home-screen
  `StatusWidgetProvider` (state cached in the `opencode_widget` SharedPreferences).
- **Blocking prompts (permission + question) are app-wide**, owned by `AppViewModel.prompts` and
  rendered in `MainActivity` — NOT inside `ChatScreen`. They must show on any screen (and when the
  server is the TUI on another port). Two traps that caused "no sheet ever appears":
  (1) the SSE stream is directory-scoped, so subscribing with a `projectDir()` captured at VM init
  (often still `null`) silently misses every event — always resubscribe on `currentDirectory` change
  (`collectLatest`); (2) `server.heartbeat` arrives even when the stream is NOT delivering for the
  selected instance, so heartbeats must not count as liveness or the poll fallback is suppressed.
  (3) the stream carries events for EVERY session in the folder, so consumers must filter by
  `sessionID` (see `ChatViewModel.isOwnSession`) or a busy/idle session elsewhere glitches this one.
- mDNS resolves the **LAN IP**, not Tailscale; use the "Tailscale (remote)" field (`100.x.y.z` or
  `<mac>.ts.net`, https if `.ts.net`).
- **Update check avoids the GitHub REST API** (rate limit): `GET /releases/latest` 302-redirects to
  `/releases/tag/v<ver>` (parse the final URL), and the fixed
  `/releases/latest/download/app-release.apk` always serves the newest asset. Install needs
  `REQUEST_INSTALL_PACKAGES` + a `FileProvider` over `cacheDir/update/` (`res/xml/file_paths.xml`);
  on Android 8+ if `canRequestPackageInstalls()` is false, send the user to
  `ACTION_MANAGE_UNKNOWN_APP_SOURCES`. **Caveat:** the release APK must be signed with the same key as
  the installed app (CI falls back to the debug key) or the install fails. "Later" persists a skipped
  version until a newer one appears.
  **Manual check (Settings → About):** `checkForUpdate(force = true)` sets a `checkingUpdate` flag
  (the row shows a spinner + "Checking…" and ignores repeat taps), clears the stale message, and
  reports the outcome in the row's supporting text ("You're on the latest version (v…)" / "v… is
  available" / "Could not reach GitHub"). There is **no sticky "dismissed" flag** in MainActivity —
  it used to suppress the prompt for the rest of the process, so after tapping "Later" once a manual
  check set `Available` but showed nothing at all (looked unresponsive). Dismissing still records the
  skipped version so the launch-time check stays quiet.

## Open / next ideas

- Remote `http(s)` image parts (currently only `data:` URLs render inline), image
  thumbnails/compression before upload, incremental refresh for `session.something` events
  (currently full refetch), update check only over Wi-Fi + manual "check now" button, widget for
  multiple sessions, richer wide-screen layout (three panes / list-detail for servers),
  per-model Go usage / Zen balance (not exposed by the public usage endpoint).

### Tablet layouts (`opencode-android-app-895`)

Checked on the **Medium Tablet** emulator (2560×1600, 1280×800 dp) against `make serve`-style local
opencode 2.x on :4199 (`adb reverse`), landscape and portrait, plus phone-sized overrides of the same
emulator (`wm size`/`wm density`, reset afterwards).

- **Side rail on wide screens (≥ 720 dp):** `MainActivity` draws one `AppNavRail` next to the
  `NavHost` whenever the current destination is a tab (Sessions, Code — including the wide `editor`
  route, Terminal, Settings-as-tab) and provides `LocalNavRail = true`; `AppBottomBar` renders nothing
  then, and `WideCode` skips its own rail/bottom bar and pads for the gesture bar itself. Before, the
  Sessions bottom bar only spanned the list pane and each tab placed it differently. Labels show when
  the screen is ≥ 480 dp tall (tablets); a landscape phone keeps the icon-only rail, which also gives
  the session list back the bottom bar's height. Pushed screens (chat, diff, viewer) and the server
  list's Settings have no rail.
- **Sessions │ chat:** the open session is highlighted in the list (accent fill + border). The list
  pane is 40 % of the width clamped to 300–420 dp, so the chat gets the rest. Both panes paint the
  theme background (the empty detail pane used to show the dark window colour in light mode).
- **Readable width:** Settings and the server list are a centered column ≤ 760 dp
  (`Modifier.readableWidth()` in `Ui.kt`) instead of stretching across 1200 dp.
- **Code:** the device-screen placeholder text is no longer cut off at two lines.
- **Checked:** servers, sessions + chat (landscape and portrait), Code with a file open, Terminal with a
  live shell, Settings; phone portrait (bottom bar back, no rail) and phone landscape (icon rail).
- **Small Tablet emulator (7", 1920×1200 at 320 dpi = 960×600 dp landscape, 600×960 dp portrait):**
  landscape gets the labelled rail, sessions │ chat and the IDE layout; portrait (600 dp) keeps the
  phone layout on purpose — two 300 dp panes would squeeze the chat. One fix: at 600 dp of height the
  Code bottom panel used to open by default and take ~half the screen (the editor showed ~6 lines),
  and stayed while typing. `WideCode` now has `roomy` (height ≥ 720 dp): only then does the panel
  start open, use the taller Metro/Android heights, and stay up while the editor has the keyboard.
  Below that it starts collapsed (tab strip at the bottom, one tap to open).
- **Not checked:** a real tablet, foldables (the Pixel Fold AVD exists but wasn't booted), split-screen
  multi-window resizing.

### Resizable and hideable panes (`opencode-android-app-tjx`)

- **`ui/common/SplitPane.kt`:** `PaneState` (size + visible, saved in the `pane_layout`
  SharedPreferences per key and orientation) and `HorizontalSplit` (sized pane | rest, 1 dp line with a
  24 dp touch strip drawn over both panes, double-tap resets). Dragging below half the pane's minimum
  hides it and keeps the size it had when the drag started, so it reopens at that width; a hidden pane
  leaves a 14 dp edge with a chevron (tap or drag out). `verticalResize` turns drags on a header into
  height changes.
- **Used for:** Sessions │ chat and Files │ preview (`WideTwoPane`, keys `sessions.list` /
  `files.list`, 260–640 dp), Code tree (`code.tree`, 180–440 dp), device column (`code.side`,
  240–560 dp, only ≥ 1000 dp), bottom panel height (`code.panel`, ≥ 120 dp; drag the tab strip, which
  shows a grip; visibility follows the open tab). Each split keeps the other side ≥ 360 dp.
- **Toggles:** three header buttons in Code (tree, panel, device column; blue = shown). Shortcuts
  Ctrl+B / Ctrl+J / Ctrl+Alt+B work both inside the editor (new `Mod-b`/`Mod-j`/`Mod-Alt-b` keys in
  the CodeMirror bundle → `onCommand` → `EditorViewModel.layoutCommands`) and from the rest of the
  layout (`onPreviewKeyEvent`). The editor bundle was rebuilt (`tools/editor-bundle`, `npm run build`).
- **Checked on the Medium Tablet emulator** (and its display set to 960×600 dp for the small-tablet
  size): drag to resize all four splits, drag to hide and tap the edge to show, double-tap reset, sizes
  kept across an app restart, header toggles, Ctrl+B and Ctrl+J from inside the editor, opening the
  collapsed bottom panel by dragging its strip up.
- **Flicker opening Code (fixed):** screen recordings showed one dark frame (~33 ms) when switching
  Sessions → Code in light mode. The editor WebView (always composed, even with no file open) draws its
  first frame outside its own bounds, over the rail, header and tree, and the page's background was
  hard-coded dark (`--oc-bg`) until the theme script ran. `editor.html` and `terminal.html` now have a
  transparent page background, so the WebView's own background (set from the app theme) shows; both
  WebViews also stay `INVISIBLE` until their page reports ready, and the activity's window background
  follows the theme (the XML theme's dark colour showed in light mode). Recorded 6 switches after the
  fix: no dark frame (before: 2 of 3). Editor and terminal checked in light and dark.
- **Not checked:** Ctrl+Alt+B and the shortcuts with focus outside the editor (adb key combos only
  reached the WebView), Files │ preview drag (same component as Sessions), a real tablet.

### Tablet workflow: review pane, Ask agent, terminal tabs (`opencode-android-app-a0n`)

- **Review split (wide ≥ 720 dp):** the Sessions layout is now an explicit `HorizontalSplit`
  (`sessions.list`, 260–640 dp) rather than `WideTwoPane`. The chat app bar gets a review button; it
  hides the session list, remembers whether it was shown, and draws chat │ `ReviewPane` through
  `HorizontalSplit(sizedAtEnd = true, "chat.review", 360–760 dp, rest ≥ 360 dp)`. The pane has
  **Changes** (embedded `DiffScreen`) and **File** (embedded `FileViewerScreen`, read-only, with
  **Edit** → the Code tab) tabs, plus a close button. A message's `Diff` link and the chat menu's
  View diff open the pane in place instead of pushing `Routes.DIFF`; system back closes the pane; the
  phone still pushes `DiffScreen`. The chat must keep ≥ 360 dp, so opening the review hides the list.
  `DiffViewModel` now also subscribes to `session.diff` (debounced 500 ms, filtered by sessionID),
  which keeps a pane that stays open beside a live turn current. `ReviewPane` needs
  `statusBarsPadding()` — without it the segment row sits under the system status bar and taps land
  on the status bar overlay (found on the Pad).
- **Ask agent (prefilled, never auto-sent):** `ui/common/AgentPrompt.kt` builds one fenced block with
  a provenance header, capped at 12k chars (`… (truncated)`):
  `File: path (lines a-b)` + Kotlin/TS fence · `Terminal output:` + `console` · `Changes in: path` +
  `diff` · `Android logcat:` + `log`.
  `AppViewModel` holds the draft (`draft: StateFlow<Draft>`) and the last chat on screen
  (`lastChat`); `ChatViewModel.prefill()` appends to whatever is typed. The entry points:
  editor selection (CodeMirror `askAgent` command → bridge `onAskAgent(path, start, end, text)`;
  exposed as an `Ask` key in the accessory row and in the ⋮ menu), terminal (native long-press →
  visible/all output; xterm's **Ask agent** button → `__ocAskAgent`), diff file headers (chat icon →
  that file's patch, or computed lines when the server only sent before/after), and logcat's **Ask**.
  `MainActivity`'s `askAgent(serverId, text)` reuses `lastChat` when the project folder matches, else
  creates a session (`AppViewModel.createSession`); on tablets it selects it in Sessions, on phones it
  pushes `Routes.CHAT`. No chat open and creation fails → Sessions opens with the draft still queued.
- **Embedded terminal tabs:** `TerminalScreen(embedded = true)` shows a compact scrollable PTY tab
  strip (title/command, active fill, × → `kill`) and a **+** menu (default shell / `ptyShells`).
  Switching calls `attach` (the process lives on the Mac; the server replays scrollback), and the
  strip survives panel hide/show and rotation because `TerminalViewModel` is scoped to the Code
  nav entry. Empty state: "Pick a tab to attach" / "New terminal". The top-level Terminal tab is
  unchanged.
- **Ctrl+` / focus-independent pane shortcuts:** `MainActivity` sets a `codeShortcut` handler while
  `CodeScreen` is composed and `dispatchKeyEvent` consumes Ctrl+B / Ctrl+J / Ctrl+` **before** the
  focused WebView. Compose's `onPreviewKeyEvent` only sees keys while a Compose node owns focus, so
  the terminal/editor WebViews swallowed them. `xterm` also catches Ctrl+` in `terminal.html` and
  calls back through the bridge (belt and braces). Settings → Appearance → **Editor pane shortcuts**
  (`ServerStore.paneShortcuts`, default on) disables all three (and the CodeMirror `Mod-b/j/\``
  keymap via `__ocSetPaneShortcuts`) for tmux users. Ctrl+` opens the Terminal panel even when
  another panel tab is showing; if the panel is closed it opens it.
- **WebView replay gotcha:** the xterm WebView is destroyed when the bottom panel hides, so a re-shown
  panel used to sit blank ("no output received") until the shell printed again. `XtermTerminalView`
  now calls `vm.reattach()` once the new page is ready and therefore always replays the PTY.
- **Verified on the real Xiaomi Pad 8 Pro** (25091RP04G, 3200×2136, 1163×776 dp landscape) against
  the user's opencode 2.4.5 service, and at phone width via `wm size`/`wm density` overrides: review
  split open/close/back, Changes→File→Edit, diff **Ask agent**, editor selection → **Ask** key,
  terminal → Ask agent, logcat → Ask, two PTY tabs + switch + kill + panel hide/show replay,
  Ctrl+` from terminal focus, Ctrl+B from terminal focus, the Settings toggle (Ctrl+` stops
  toggling), phone chat/back layout. Unit test `AgentPromptTest` (headers, fences, truncation).
  Not checked: 7" tablet portrait, a hardware keyboard on the Pad (adb `input keycombination` was
  used), and the helper's logcat **Ask** while no device is connected.

### Resource usage: power, RAM, storage

- **Foreground gating.** `MainActivity` reports `ON_START`/`ON_STOP` to `AppViewModel.setForeground`
  (ignoring configuration changes). While backgrounded:
  - `AppViewModel.watchPrompts` unsubscribes from the event stream (the app-wide permission/question
    collector previously held the SSE open forever), and `refreshConnection` drops from 30 s to 5 min.
  - `ChatViewModel` unsubscribes from SSE and parks its polling loop on `foreground.first { it }`
    (no timer wakeups); it does one reconciling refresh on return.
  - `DiffViewModel` stops following `session.diff`; `DiffScreen` restarts it on `ON_START`/composition.
  - With notifications **off**, all app connections close when the app backgrounds (verified: zero
    tablet→Mac sockets on :4096). With notifications **on**, `SessionWatchService` is the only
    subscriber and the shared stream stays up for notifications — same one connection.
- **Diff memory/CPU.** `DiffBody` no longer diffs every file during composition. One lazy `item` per
  file computes lines in `produceState` on `Dispatchers.Default` only when scrolled into view; sticky
  headers are kept, and a file renders at most 3,000 rows before pointing at the editor. A 22-file
  session used to build every `DiffLine` list up front.
- **Terminal.** Scrollback is 1,000 lines (same as xterm's default, was 2,000) and the xterm raw
  buffer is 1,024 chunks (was 8,192), bounding the worst-case Kotlin heap when the panel is hidden or
  the renderer is slow.
- **Storage.** `CacheStore` keeps the 30-day prune and adds a 24 MB payload cap, deleting oldest rows
  in batches every ~100 writes; the outbox key is never pruned. `Updater` deletes a downloaded update
  APK on the next process start (it was ~25 MB left in cache after installing).
- **Widget/misc.** `StatusWidget.update` skips the `AppWidgetManager` IPC when title/status/snippet
  are unchanged (it is called on every chat refresh); `SessionWatchService` fetches the session title
  once per finished turn instead of twice (notification + widget).

### Font size + pinch zoom (`opencode-android-app-jqy.5`)

- Device-wide `editorFontSize` (default 13) and `terminalFontSize` (12) in `ServerStore`; Settings →
  Appearance has −/+/Reset rows (10–24 sp). Editor applies live through `__ocSetFontSize`; xterm sets
  `term.options.fontSize` and re-runs `fit()`, which sends the new cols/rows; the native renderer
  rebuilds its `TextStyle` and the existing cols/rows effect resizes the PTY.
- `ui/common/PinchZoom.kt` (`Modifier.pinchToZoom`) observes the Initial pointer pass and consumes
  only while a second finger is down, so taps/drags still reach the WebView or terminal. Values are
  clamped by `FontScale` and persisted 350 ms after the gesture ends (not per frame).
- Verified on the Pad: Settings steps and persists across a process restart; editor font 14 applied
  live; terminal setting stored. Pinch itself is not scriptable with adb `input` (single pointer).

### Terminal profiles (`opencode-android-app-jqy.8`)

- `data/model/TerminalProfile.kt` (id, name, command, one-argument-per-line args, project-or-absolute
  cwd, env map, login-shell flag) persisted in `ServerStore.terminalProfiles` (JSON) plus
  `defaultTerminalProfile`. Env values are app-private DataStore only and never logged.
- `TerminalProfiles` holds the pure validation/formatting: one arg per line (no shell parsing),
  `KEY=VALUE` env parsing with variable-name checks, `-l` only for shell commands, absolute cwd
  without `..`, sanitising blanks. Unit-tested (`TerminalProfilesTest`).
- `TerminalViewModel.create(profile)` sends command/args/cwd/env/title to `POST /api/pty` (project
  cwd unless overridden). Tab title is the profile name.
- Settings → Terminal profiles: list with default radio, Edit/Delete, Add dialog with tmux / Git
  status / Shell presets, login-shell and custom-cwd switches, inline validation.
- The Terminal `+` starts the **default profile** on tap; long-press opens the menu (default shell,
  profiles, detected shells). Embedded tabs and the top-level tab share the menu.
- Verified on the Pad: create/edit/default/delete profiles, one-tap default creates a PTY with the
  profile title + project cwd, long-press menu; test profiles cleaned afterwards.

### Remote chat images (`opencode-android-app-jqy.7`)

- File parts with `image/*` now render both `data:` and `http(s)` URLs. `RemoteImagePolicy` allows only
  http/https with a host, caps downloads at 10 MB, pixels at 24 MP, and downsamples the longest side
  to 1600 px. Redirects re-check the final URL; no `Authorization` header is ever attached (arbitrary
  hosts must not see the server password).
- `RemoteImages` loads on `Dispatchers.IO` with an in-memory LRU (16 MB) and a disk cache under
  `cacheDir/remote-images` capped at 32 MB, oldest-first, atomic temp-file writes. Loading shows a
  spinner; failure shows "Couldn't load image · name". Tapping still opens the fullscreen pinch viewer.
- Content descriptions use the filename. Markdown has no image syntax today, so only file parts are
  affected. Unit tests cover schemes, caps and sampling.

### Pen sketch attachments (`opencode-android-app-jqy.6`)

- Chat attach menu → **Sketch**: a fullscreen Compose canvas (no extra dependency) with 5 colors,
  pen-width driven by `PointerInputChange.pressure` (finger = fixed), eraser, undo/redo/clear.
- Export rasterises the strokes into a bitmap at screen size (capped at 2400 px) and writes
  `cacheDir/sketch/sketch-<ts>.png`; `FileProvider` (`cache-path sketch/`) gives the normal
  `ChatViewModel.addAttachment` URI. Sending uses the existing preview/send path.
- Cleanup: the cache copy is deleted as soon as the attachment leaves the composer (removed or sent),
  and `SketchFiles.cleanup` removes leftovers older than 24 h when the pad opens. No storage permission.
- Rotation resets the canvas (documented); strokes are in-memory only. Unit tests cover naming,
  staleness and FileProvider-path recognition. Verified draw → attach → thumbnail → remove → cache
  file gone on the Pad.

### File upload and download (`opencode-android-app-jqy.4`)

- `FileWriter` now has byte-level `writeBytes`/`readBytes` (same atomic native route or base64 PTY
  fallback as the editor), capped by `FileTransfer.MAX_BYTES` (16 MB) and still path-checked by
  `EditorFiles.resolve`. Editor saves keep their 2 MB cap.
- **Upload:** the Files tree (top bar on phones/full Files screen, compact header in the tablet
  explorer) opens `OpenMultipleDocuments`; metadata is resolved on IO, oversized files are rejected,
  and a confirmation lists target folder + sizes with an explicit overwrite warning. Upload runs
  sequentially with an indeterminate progress dialog and Cancel; confirmed overwrites use `force`.
  After the batch the listing refreshes.
- **Download:** `FileViewerScreen` gets a Save-to-Downloads action using `CreateDocument`; V2 streams
  exact bytes through `OpenCodeApi.streamFile` / `FileWriter.downloadTo` straight to the SAF stream so
  large binaries (APKs etc.) aren't capped at 16 MB. Downloads live in app-scoped `FileDownloads`
  (keyed progress state + foreground `FileDownloadService` with a progress notification), so they
  keep running when the viewer closes or the app is backgrounded; the viewer shows percent/bytes and
  a progress bar. 1.x falls back to `readBytes` (16 MB PTY path).
- Verified on the Pad: 18 B upload landed verbatim in the project; `AGENTS.md` downloaded with a
  matching SHA-256. Unit tests for target-path sanitising/size labels.
- **Long-press Download:** the Files browser, Recent/search results and the Code tab's
  `ProjectFileTree` add **Download** to `FileEntryMenu` for files. `rememberFileDownload`
  (`FileBrowserParts.kt`) runs the same `CreateDocument` picker and hands the path to
  `FileDownloads.start` / `FileDownloadService`, so downloads keep running with the progress
  notification and final Done/Failed notification. Launcher lifecycle comes from the hosting
  composable (tree or Files screen); directories never show the item.
- **Copy path:** `FileEntryMenu` adds **Copy path** for files and folders (project-root-relative
  `node.path`, clipboard + "Path copied" toast), wired in the Code tree rows, search results and
  Recent files (`ProjectFileTree`) plus the Files list/search rows (`FilesScreen`). Recent files in
  the tree now also render their long-press menu (it previously set state without a menu). Compile
  checked; not yet device-tested.

### Project content search (`opencode-android-app-jqy.1`)

- Helper `search.content` (`helper/src/search.ts`): validates the project root, spawns **rg --json**,
  falls back to **git grep -n -I -F**, then **grep -RIn -I**; always argument arrays, never a shell.
  Returns up to 500 matches across 200 files, 500 chars per line, 8 MB stdout cap and a 15 s timeout.
  Binary files skipped; glob and case-sensitivity supported.
- `search.cancel {token}` kills the running child. The helper stores children by token; the app sends
  it whenever the query changes/clears or the ViewModel is cleared, so a fast typist doesn't leave a
  repo scan burning CPU.
- Files → Content search uses the helper when Ready, groups matches by file, shows line numbers and a
  "showing first N" note; tapping a match opens the editor at that line. Case (`Aa`) and a glob field
  are inline. Without the helper, opencode 1.x still uses the server route; 2.x shows "Content search
  needs the Mac helper".
- Verified on the Pad against this repo: grouped matches, case toggle (no results for `AnimateItem`
  with case on), glob `*.md` → none / `*.kt` → matches, tap opens line 804, helper-stopped state shows
  the requirement. Helper tests (`search.test.mjs`) cover cross-file matches, case, glob, caps and
  invalid queries; Kotlin `HelperSearchTest` covers parsing/params.

### Per-file git staging (`opencode-android-app-jqy.2`)

- `GitChange` now exposes `staged`/`unstaged`/`untracked`, the rename `originalPath` and every path
  needed by git (`paths`). `parseStatus` unquotes both sides of `old -> new`; `GitRunner` batches
  `git add --`, `git restore --staged --` (reset fallback), `git restore --worktree --` (checkout
  fallback) and `git clean -f --` with one `gitPaths()` argument list per call (single-quoted, never a
  shell string). Unsafe blank/NUL/newline paths are rejected.
- Changes panel: separate **Staged** and **Changes** groups, a checkbox per row plus All/None,
  Stage/Unstage selected batches, and a trash action per unstaged file. Discard opens a confirmation
  with the file's diff (untracked shows the new file; tracked shows the worktree diff). Destructive
  actions never run without that confirmation.
- Commit only commits the index (`git commit`, no add). The commit sheet says how many files are
  staged and has a **Stage all changes first** checkbox to keep the old `add -A` behavior as an
  explicit fallback.
- Verified on the Pad: untracked discard preview + delete, select→Stage→Staged group, select→Unstage,
  staged-only commit (then `git reset --soft` removed the test commit), and paths with spaces parse
  correctly. Unit tests cover grouping, renames, quoting and unsafe paths.

### Notification permission actions (`opencode-android-app-jqy.3`)

- Permission notifications now carry **Allow once / Always / Deny** actions. Intents are explicit
  broadcasts to `NotificationActionReceiver` with only server/session/request IDs, the decision and the
  notification ID — never the password. The receiver is not exported.
- On tap it loads the server from `ServerStore`, fetches pending permissions for the current folder,
  and only replies when `NotificationActions.findRequest` finds the same request ID **and** session.
  It sends the legacy and V2 reply shapes (same as the in-app sheet), then cancels the notification.
  A duplicate tap is ignored (`handled` set, capped at 200).
- Offline/401/timeout/stale request: the notification is canceled and the app opens so the request can
  be answered there. `permission.replied` also cancels the matching notification.
- Every notification now has a content intent that opens the app; question notifications therefore
  have the "Open to answer" path. Quick reply is intentionally not added (no safe plain-text chat
  endpoint to call from the receiver).
- Matching/decision rules are unit-tested (`NotificationActionsTest`). No real permission prompt was
  available during verification; the receiver and notification actions are compiled into the merged
  manifest and the build/tests pass.

### Search fields + effective agent/model chips

- `ui/common/SearchField.kt` is the single editable field used by Files search/glob, the Sessions filter
  and the Go-to-file palette. It mirrors the Code header's "Go to file" pill (rounded surface, 40 dp,
  search glyph, clear action, optional trailing hint), so all search/filter inputs look the same.
- The chat composer's Agent/Model chips now show the session's **effective** values when the user
  hasn't overridden them: agent from the last assistant message (`agent`/`mode`, falling back to part
  metadata) and model resolved through the providers list to its short name. A pick still shows the
  override; an empty new chat shows "Default". The per-message byline uses the same agent precedence,
  so the chip and byline agree (`build · DeepSeek V4.1 Flash 1017`).

## Keyboard support (tablet + physical keyboard) (`opencode-android-app-10s`)

Built for a tablet with a keyboard case/USB/Bluetooth keyboard. The app now works without touching
the screen, and the terminal behaves like a real terminal instead of a text field.

- **Routing:** `MainActivity.dispatchKeyEvent` sends every hardware key to the shared
  `ShortcutHost` before the view hierarchy, so shortcuts still work while the editor/xterm WebViews
  own focus. Screens register with `OnAppShortcut(priority)` (`ui/common/KeyboardShortcuts.kt`);
  newest wins on a tie, higher priority first. The old single-purpose `setCodeShortcut` callback is
  gone; `CodeScreen` registers Ctrl+B / Ctrl+J / Ctrl+` through the host.
- **Global:** Ctrl+1–5 Code · Sessions · Beads · Terminal · Settings, Ctrl+Tab / Ctrl+Shift+Tab cycle,
  F1 (Sessions/Beads/Chat/Settings — Code/Terminal keep it for the shell) or Ctrl+Shift+/ opens the cheat
  sheet. Beads adds Ctrl+F (filter) / Ctrl+N (new ticket) / Ctrl+R (refresh). `AppShell`/`AppBottomBar` show a focus ring on every tab; `TabFocus` remembers whether focus
  was on the tab strip and moves it to the newly selected tab after a keyboard switch (instead of
  leaving the ring on the old one).
- **Focus/interaction:** Tab/Shift+Tab traversal works through Compose; arrows move between session
  cards. Focus rings were added to the nav bar/rail, session cards, file rows, project tree, diff
  files, Git changes, editor recent files/changes, Settings rows/switches/radios, segmented controls,
  prompt options and the connection chip. Enter/Space activate the focused control.
- **Sessions:** Ctrl+F focuses the filter (SearchField `FocusRequester`), Ctrl+N creates a session
  (opens it), Ctrl+R refreshes sessions + branch.
- **Chat:** Ctrl+Enter (or Cmd/Meta+Enter) sends from anywhere in the chat; in the composer Esc
  clears focus and hides the IME, Shift+Enter keeps inserting a newline.
- **Files:** Ctrl+F focuses the Files search; Enter opens a focused file/folder.
- **Terminal:** `TerminalKeys.kt` maps non-text hardware keys for the native renderer — arrows,
  Tab/Shift+Tab, Esc, Backspace (only generated when the hidden field is empty), forward Delete,
  Home/End, PageUp/PageDown, Insert, F1–F12, Ctrl+A–Z as control bytes, Alt+letter as ESC+letter,
  Ctrl+Space as NUL, plus Ctrl+Shift+C/V for copy-visible/paste. xterm handles hardware keys itself.
  `rememberPhysicalKeyboard` auto-focuses the terminal when a real keyboard is attached and hides the
  IME; the hidden field is focused without opening the soft keyboard.
- **Settings → Appearance:** `Tab shortcuts` switch (default on, turn off when a shell needs
  Ctrl+1–5/Ctrl+Tab) and a `Keyboard shortcuts` row that opens the same F1 cheat sheet. The catalog
  lives in `KeyboardShortcutCatalog` — keep it in step with handlers.
- **State:** `ServerStore.appShortcuts` (`navigation_shortcuts`) stores the toggle; the help dialog
  is `KeyboardShortcutsDialog`.

### Verification (Medium_Tablet emulator, Android 17, hardware keyboard enabled)

opencode 2.5.1 via `make serve` on :4199, `adb reverse tcp:4199 tcp:4199`, debug build on a
2560×1600 (1280×800 dp) tablet. Confirmed: Ctrl+1/2/3/4 switch tabs; the target rail item receives
focus (not the old tab); F1 opens the cheat sheet on the Servers/Settings surfaces; Tab/Shift+Tab
move focus; Ctrl+F focuses the session filter; arrow Down moves to the next session; Enter opens it;
Ctrl+B toggles the Code tree; Settings shows the new Tab shortcuts toggle and shortcut row. Terminal
opened with the hardware keyboard attached and received injected text without tapping the terminal
area. Connected `ShellUiTest` (9 tests, including the dialog) and all JVM tests pass;
`TerminalKeysTest` covers the control/arrow/function sequences. **Not verified:** a physical tablet
keyboard (emulator only), and whether Android shows the soft IME on a real device (the system
"Show virtual keyboard" setting decides for WebViews; the terminal asks to hide it, and shortcuts
only reach the activity when the IME is not taking the keys).

---

## Beads kanban tab (Mac helper)

- **Helper** (`helper/src/beads.ts`, advertised as `beads` in `/helper/info`):
  - `beads.list {root}` → requires `root/.beads`, runs `bd list --json --all --limit 0` and
    `bd blocked --json` in parallel, returns `{issues, blockedBy, fetchedAt}`. Dependency-blocked
    issues stay `"open"` in beads, so the app places them in **Blocked** using `blockedBy`.
  - `beads.show {root, id}` → `bd show <id> --json` + `bd comments <id> --json` (comments failure
    is non-fatal and reported as `commentsError`); the sheet opens with board-list fields immediately
    and swaps to fresh `show` detail/comments when it lands.
  - `beads.setStatus {root, id, status, from?}` → `bd update <id> --status <status> [--if-status <from>] --json`
    (stale guard exits 13 → error text; app resyncs). `beads.create {root, title, description?,
    priority?, type?}` → `bd create --json --title … -p … -t … [-d …]`.
  - No shell: `spawn("bd", args, {cwd: root})`; ids/statuses/types validated with allowlists. Errors
    surface `bd`'s stderr (e.g. missing `bd`, no `.beads`, schema mismatch) and are shown in the app.
- **App:** `Beads` tab (`Routes.beads(serverId)`); board columns Open/In progress/Blocked/Deferred/
  Closed with priority P0–P4, type, labels, assignee, comment count and blocker line; filter field;
  detail sheet shows badges/alerts (overdue, expired claim lease/heartbeat), status chips, full
  details (assignee/owner/created-by, all labels, external ref, pinned, parent, estimate, due/defer,
  started/closed/updated/created, links counts, metadata, revision), description, acceptance criteria,
  design, blockers/dependencies/dependents (resolved names+status), notes (verbatim), and comments
  (author/timestamp/text via `beads.show`); New-ticket sheet
  (title/description/priority/type). Foreground-only 10 s poll + immediate refresh on open/folder/
  helper-ready; last good board cached under `beads:<server>:<dir>` and shown with a helper-offline
  banner when unreachable. Helper not ready/feature missing states link to Settings/Retry. Root comes
  from `currentDirectory` (or `/path` `directory` for Server default).
- **Tests:** helper `helper.test.mjs` (`beads: list, show+comments, status update with guard,
  create` against a fake `bd`); JVM `BeadsJsonTest` (parse incl. all detail fields/show/comments,
  params/cache) + `BeadsModelTest` (columns incl. dependency-blocked, sorting, filter, estimates,
  overdue/lease, dependents); Routes/CommandPalette/ShellUiTest updated for the fifth tab.
- **Not yet verified on a device** in this environment (no emulator attached); live `bd` calls need a
  real `.beads` project and matching `bd` schema.

## Incoming Android share target (WhatsApp chats/images)

- `MainActivity` declares `ACTION_SEND` (`text/plain`, `image/*`, `application/zip` /
  `application/x-zip-compressed`) and `ACTION_SEND_MULTIPLE` (`image/*`) filters, so the app appears in
  the system share sheet. `ShareIntake.read()` runs on IO right after `onCreate`/`onNewIntent` because
  the URI read grant belongs to the incoming intent.
- `ShareIntake` resolves shared content: `EXTRA_TEXT` or a `.txt` URI becomes composer text; shared
  images are copied to `cacheDir/media` as attachments; WhatsApp "export chat with media" `.zip`
  archives yield `_chat.txt` text plus image entries (videos/audio ignored). Caps: 4 MB text, 20
  images / 16 MB each / 40 MB total; skipped images/text/archive failures surface as a toast notice.
- After the active server is known, a parsed share opens `ShareTargetSheet` listing sessions in the
  current folder (filter + timestamps) plus **New session**; picking one calls
  `MainActivity.deliverPrompt`, which sets the draft and opens that chat (wide Code dock included).
  `AppViewModel.Draft` carries `attachments` (prepared `SharedAttachment`s) and a target `sessionId`;
  `ChatScreen` consumes it via `ChatViewModel.prefill()` + `addPreparedAttachments()`. Nothing
  auto-sends and no keyboard is forced. Ask-agent entries still auto-target `lastChat`/new session.
- Validated: `:app:compileDebugKotlin`, `:app:testDebugUnitTest`, `:app:assembleDebug` pass; merged
  manifest contains the share filters. **Not verified on a device:** WhatsApp share sheet flow and zip
  media extraction with real exported archives.

### Reasoning chip follows effective model

- `ChatComposer` now reads reasoning variants from `selectedModel ?: effectiveModelOption` (the model
  on the last assistant message) and, when no model is explicitly picked, shows/checks the last
  assistant's reasoning `variant` (validated against the model's offered variants).
- `ChatViewModel.selectVariant` materializes the effective model when needed and persists
  `provider/model#variant`, so picking a reasoning level without a model pick still sends that model
  and level. `selectModel` keeps an existing variant only if the new model offers it.
- `Message.variant` is mapped from V2 `model.variant` (history via `mapMessage` and live
  `session.step.started`); cached old messages default to null. Pure helpers
  `effectiveModelOption` / `effectiveReasoningVariant` live in `ChatExtrasLogic.kt`.
- Verified with `:app:compileDebugKotlin` and `:app:testDebugUnitTest` (updated `V2LiveEventsTest`
  and `ChatExtrasLogicTest`); not device-tested in this environment.

---

## Verification

Code editor (Nov 2026, opencode **2.2.6** via `make serve`, emulator Pixel API 36 / WebView 149):
opened `src/screens/Signup.tsx` from the Code tab, edited with the soft keyboard + key row (pairing
quotes, ←/→, undo), saved → bytes on the Mac matched (hash-verified), `git status` showed `M`; edited
the file on the Mac then saved on the phone → conflict dialog, diff, Overwrite; Ctrl+S / Ctrl+P / Ctrl+F
from a hardware keyboard; landscape phone (rail + tree + editor + live terminal panel); tablet portrait
and landscape (tree │ editor │ Git panel │ emulator slot); Commit with a message containing quotes and
`$(…)` landed verbatim. JVM tests: `EditorFilesTest` (14) + `FileWriterIntegrationTest` (3, opt-in
`OC_IT=1`: native route, PTY writer with a 1.5 MB CRLF file, PTY exact-bytes read, conflicts, `../`
refusal). **Not yet verified:** a real 1.x server (PTY read/write paths are exercised against 2.2.6 by
forcing them), very large files' typing performance. **Physical device (vivo I2219, Android, WebView
157):** release build installed over 0.1.52 (data kept); over USB (`adb reverse` → `make serve`) opened
`Signup.tsx`, typed with the soft keyboard + key row (`=`, `{ }` pairing, auto-indent), saved (Mac
bytes correct, git count updated), conflict prompt + **Reload**, landscape IDE layout; then browsed the
real `onboard_v3` project read-only over Tailscale on the user's opencode service.

Validated against opencode **1.18.31** live server: sessions, messages, prompt_async, command, diff,
SSE, file list/content, find/find-file, provider/agent, PATCH title. `make serve` starts a local test
server on :4199 (password `secret`).

Validated against opencode **2.0.26** live server (on a real device): version auto-detect, sessions
list + `?directory=` filtering, project/folder picker, git branch bar, chat load/render
(text/reasoning/tool), send + live SSE streaming, agent/model/command lists, files list/navigate/read
(+ syntax highlighting), file find, terminal create + shells + ticket + websocket, session diff
(patch rendering). V1 path is unchanged.

Checked against **2.1.4**: user-message attachment shape (`files:[{data,mime,source,name?}]`, inline
base64 for phone/clipboard images) and V2 image mapping. (The 2.1.4 checks were API-level; the
fullscreen image viewer is Compose-only and needs a device smoke test.)
