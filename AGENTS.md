# OpenCode Mobile — Android client for opencode

Native Android (Kotlin + Jetpack Compose) client for the opencode HTTP server API.
Lets a phone connect over Tailscale to an opencode server running on a Mac:
write code in a CodeMirror 6 editor that saves to the Mac, view/resume sessions, chat (live SSE
streaming), browse the project, review session diffs and commit.

## Quick start

See **`PROGRESS.md`** for the compact project handoff (architecture, integration gotchas, status,
per-feature notes with their bead ids). This file is the maintainer's guide; the **project skills** in
`.agents/skills/` (also linked from `.claude/skills/`) are step-by-step recipes for the recurring jobs:

| Skill | Use it to |
|---|---|
| `verify-on-device` | Run the app against a local/mock opencode server on an emulator or USB phone, drive it with the `device_*` MCP tools (adb fallback), check phone/tablet widths |
| `ship-release` | Do a release when the user says "ship it" (docs first, `make ship`, no GitHub polling) |
| `opencode-api` | Add or change a call to the opencode server so it works on **both 1.x and 2.x**, including live (SSE) events |
| `editor-bundle` | Change the CodeMirror editor (JS bundle in `tools/editor-bundle/`, bridge to Kotlin) |
| `mac-helper` | Work on the optional Mac helper (`helper/`, Node/TS) and its app side |
| `beads` | Track work with `bd` |

```bash
make build        # assembleDebug → app/build/outputs/apk/debug/app-debug.apk
make release      # assembleRelease (signed w/ debug key unless keystore.properties exists)
make install      # adb install the debug APK
make serve        # local opencode test server on :4199 (password: secret)
make ship         # bump version, build release, push main + v* tag (see Release workflow)
```

Requirements: JDK 17, Android SDK 36 (compileSdk), Gradle 8.13 (wrapper included).
No local.properties needed — `ANDROID_HOME`/SDK on PATH is enough.

## Release workflow (when the user says "ship it" / "push it" / "release it")

Always do ALL of these, in order:

0. **Update ALL docs before shipping** (ship.sh auto-stamps the version, but the *content* must be
   current first):
   - `PROGRESS.md` — compact handoff (features done, gotchas, open items).
   - `README.md` — user-facing feature/screen list, setup, usage.
   - `AGENTS.md` — architecture, conventions, endpoints, status/next ideas.
   - `README.linux.md` — if the Linux/server notes changed.
   - `CLAUDE.md` — if it mirrors anything you touched.
   If a change adds a screen/feature or alters behavior, it must be reflected in the relevant docs
   (at minimum `PROGRESS.md` + `README.md`).
1. **Bump the version**: run `./scripts/ship.sh [patch|minor|major|<x.y.z>]` (default `patch`).
   It bumps `versionCode` (+1) and `versionName` in `app/build.gradle.kts`, stamps `PROGRESS.md`,
   builds `assembleRelease`, commits, pushes `main`, tags `v<versionName>`, and pushes the tag.
   The tag triggers CI (`.github/workflows/build.yml`) which builds the APK and creates a GitHub Release.
2. If the user asked for a specific bump type, pass it (e.g. `make ship minor`); otherwise default to `patch`.
3. **Do NOT poll the GitHub API to verify** (rate limits — the user has said so explicitly). No
   `curl https://api.github.com/repos/.../releases` and no Actions-run polling. After `ship.sh`
   prints "Shipped vX.Y.Z", you are done: report the version, commit and tag that were pushed, and
   tell the user to check the Actions/Releases tab in the browser if they want to watch CI.
4. If the CI release step 403s despite the workflow's `permissions: contents: write`, the repo-level
   default may still be read-only — ask the user to enable Settings → Actions → General → Workflow
   permissions → "Read and write permissions", then re-run.
5. Never create a version bump commit or tag without the user asking to ship (or saying ship/push/release).
6. `ship.sh` does `git add -A`; keep build artifacts (`.kotlin/`, logs) out of the tree first.
7. **Reindex this project** into the codebase-memory-mcp knowledge graph after shipping (if that MCP
   server is available), so the graph reflects the released code: `index_repository` with this
   checkout's absolute path (index even if it reports "project not found").

Note: release APK is signed with the debug key unless `keystore.properties` + CI signing secrets exist.

## How the app talks to opencode

- Mac runs an opencode server bound to `0.0.0.0` or the Tailscale IP, with a password set.
- **opencode V2 changed this:** the TUI is now a *client*, not a server. There is no
  `opencode --hostname/--port` on the root command anymore. The shared **background service** is the
  server; expose it and both the TUI and the app become clients of the same process/event bus, so
  app↔TUI updates flow both ways. Configure it once from a plain terminal (each `service set` restarts
  the server, so don't run it inside an opencode session):
  ```sh
  opencode service set hostname 0.0.0.0
  opencode service set port 4096
  opencode service set password <your-password>
  opencode service start
  ```
  Then run plain `opencode` (TUI) — it auto-discovers and authenticates to that same service.
  `opencode service get` shows the config; `service unset <key>` reverts a setting.
- Alternatively, a foreground/isolated server: `OPENCODE_SERVER_PASSWORD=secret opencode serve
  --hostname 0.0.0.0 --port 4096` (a separate process → its own event bus → no live TUI sync unless
  clients are pointed at it with `opencode --server http://127.0.0.1:4096`).
- App talks plain HTTP(S). Auth = HTTP Basic (`opencode` user + password). Server returns 401 otherwise.
- **Instance routing:** sessions/files are scoped per project folder. Almost every call passes an optional
  `?directory=<path>` query to select the project instance (sessions, messages, prompt_async, diff, abort,
  todos, file list/content, session status). The app keeps a global `currentDirectory` in `AppViewModel`
  (`setDirectory()`); pick a folder from the Sessions screen. `/project` lists known projects.
- **Two API generations, one client.** The app auto-detects and supports **opencode 1.x and 2.0**.
  `data/net/OpenCodeApi.kt` is the app-facing compat class (same methods the UI already calls); it
  probes `/api/info` (2.0 → JSON `{version}`, 1.x → 404) and delegates to either `OpenCodeV1Api`
  (Retrofit, 1.x routes) or `OpenCodeV2Api` (Retrofit, `/api/*` 2.0 routes returning raw `JsonElement`),
  mapping V2 payloads back to the internal DTOs. See `PROGRESS.md` → "opencode 2.0 (V2 API) support".
- Endpoints used (1.x; see `data/net/OpenCodeV1Api.kt`): `/global/health`, `/project`, `/project/current`, `/path`,
  `/vcs` (current branch), `/session` (GET list + POST create + GET/PATCH/DELETE by id), `/session/status`,
  `/session/{id}/message` (GET + POST), `/session/{id}/prompt_async`, `/session/{id}/command`,
  `/session/{id}/diff`, `/session/{id}/abort`, `/session/{id}/todo`, `/file`, `/file/content`,
  `/file/status`, `/agent`, `/provider`, `/command`. On 2.0 these become `/api/...` with different
  shapes/envelopes (sessions accept `?directory=`, most instance routes use `?location[directory]=`).
- **Git branch:** `/vcs` is read-only (no branch-mutating route on the server). Switching/creating
  branches runs git through a one-shot PTY (`POST /pty` on 1.x, `/api/pty` on 2.0; connect at
  `ws /pty/{id}/connect` or `/api/pty/{id}/connect?ticket=`) — see `data/net/GitRunner.kt`. The Sessions screen shows the branch and opens a picker sheet.
  The server reaps the PTY the moment the command exits, so append `sleep 60` after the exit-marker
  `printf` and stop reading as soon as the marker appears — otherwise the WebSocket connect 404s
  (`Expected HTTP 101 response but was '404 Not Found'`).
- Live updates come from the `/event` SSE stream. The app passes `?directory=` to scope events to the
  selected project instance.
- **Quirk:** SSE event type lives in the JSON body (`data: {"type":"message.updated","properties":{...}}`),
  NOT the SSE `event:` field. Parsed in `OpenCodeRepository.ReconnectingListener`.
- **Quirk:** `/session/{id}/diff` returns `FileDiff[]` where `before`/`after` are FULL FILE CONTENTS,
  not hunks. The app computes line diffs client-side (`ui/common/DiffLines.kt`, java-diff-utils).
- DTOs live in `data/model/Dtos.kt` (kotlinx.serialization, `ignoreUnknownKeys = true`).
  Ground truth: `packages/sdk/js/src/gen/types.gen.ts` in the opencode repo, or curl a live server.

## Architecture

Single `:app` module. No DI framework.

- `OpenCodeApp` (Application) owns `ServerStore` (DataStore prefs) + `OpenCodeRepository` (Retrofit/OkHttp/SSE factory).
- `data/net`: `ServerStore` (server list + active id; secrets sealed via `data/security/SecretBox.kt`
  with an AndroidKeyStore AES-GCM key, legacy plaintext migrated on read), `OpenCodeRepository`,
  `OpenCodeApi` (app-facing compat client, 1.x + 2.0), `OpenCodeV1Api`/`OpenCodeV2Api` (Retrofit
  interfaces), `NsdDiscovery` (mDNS auto-detect of `opencode-<port>` on `_http._tcp` — resolves the
  LAN IP, NOT the
  Tailscale IP; the servers screen has a separate "Tailscale (remote)" field for that), `ServerConfig`,
  `GoUsageClient` (OpenCode Go plan usage — external Bearer call, see below),
  `GitRunner` (one-shot PTY git commands: branch switch/create, status, diff, commit), `PtyOneShot`
  (the shared one-shot PTY runner), `FileWriter` + `EditorFiles` (editor read/save: native
  `POST /api/experimental/fs/write` on opencode 2.2+, otherwise an atomic base64-over-PTY writer;
  SHA-256 verified, conflict-checked, path-validated — see PROGRESS.md fact 18), `FileOps`
  (create/rename/delete through one-shot PTY scripts — no server route on 1.x or 2.x).
- `AppViewModel` (MainActivity): global state — servers list, active server, `probe()` health check.
- Screens (nav routes in `MainActivity.Routes`): servers → sessions → chat / files / file viewer / diff,
  plus `Settings` (Appearance / Notifications / OpenCode Go / About / Security).
- Screens fetch their `ServerConfig` from `appVm.servers`; ViewModels are built inline:
  ```kotlin
  val vm: ChatViewModel = viewModel(
      key = "chat_${serverId}_$sessionId",
      factory = viewModelFactory { initializer { ChatViewModel(app, server, sessionId) } },
  )
  ```
- `ui/common`: `CodeHighlighter` (Prism4j), `Markdown` (lightweight block/inline renderer: headings,
  lists, tables, quotes, rules, links, and inline images via `MarkdownImages.kt` — data URLs,
  policy-allowed http(s), project-relative paths with a base; used by chat, the file viewer preview and
  the editor's live preview pane), `ImageViewer` (shared zoom dialog), `DiffLines`, `CodeBlock`,
  `AgentPrompt` (the 12k-capped "Ask agent" draft: editor/terminal/diff/logcat headers + fences),
  `AppBottomBar`/`AppNavRail` (top-level nav: **Code · Sessions · Beads · Terminal · Settings**; `TabFocus`
  keeps keyboard focus on the selected tab after Ctrl+1–5), `KeyboardShortcuts` (activity-level
  `ShortcutHost`/`OnAppShortcut` routing + the F1/Settings cheat sheet), `HardwareKeyboard`
  (`rememberPhysicalKeyboard`), plus the redesign primitives: `OcCard`, `Segmented`, `SearchField`,
  `EmptyState`, `Banner`, `StatusPill`, `SectionHeader`, `MutedLabel`, `OcSheet`, `ToastHost`/`Toaster`,
  `OcIconButton`, focus ring.
- `ui/beads`: `BeadsScreen` + `BeadsViewModel` (kanban tab for the current project's `.beads` tickets
  through the Mac helper: columns Open/In progress/Blocked/Deferred/Closed, dependency-blocked `open`
  tickets render in Blocked via `bd blocked`; filtered board, full ticket detail sheet (description,
  acceptance criteria, design, notes, due/defer/estimate, metadata, parent/deps/dependents, lease
  expiry warning, lazy `beads.show` detail + comments) with status chips, New-ticket sheet;
  foreground-only 10 s polling, cache key `beads:<server>:<dir>`, offline helper
  states) and `BeadsModel.kt` (pure column/filter/sort/due/lease rules); wire parsing in
  `data/model/Beads.kt` + `data/net/BeadsJson.kt`.
- `ui/files`: `FilesScreen` (breadcrumb + folders/files/Recent + grouped fuzzy/content search + upload),
  `ProjectFileTree` (published reusable expand-in-place tree used by the compact Code pane; folder
  expansion, hidden toggle, search and open/edit/read-only/download/copy-path/new/rename/delete), `FileSearchModel`
  (caps/grouping/hidden filtering), `FileUploads` (multi-pick, overwrite confirm, progress), and
  `ui/file/{FileViewerScreen,HtmlPreview,ImagePreview,PreviewPolicy}` (read-only viewer, sandboxed
  HTML, raster preview, preview-kind policy).
- `ui/theme/Tokens.kt`: design tokens (`OcSpace`, `OcSize` — 48 dp touch, `OcRadius`, `OcBreakpoints`,
  `OcType`, `Modifier.minTouchTarget()`); use `OcTheme.colors` roles and these tokens, not raw numbers.
- `ui/shell`: `ShellProvider` (measures the window content → `LocalShellInfo`), `AppShell` (phone bottom
  bar / tablet rail), `CommandPalette` (`Ctrl+K`/`Ctrl+Shift+P`: recent actions, tabs, settings,
  current-directory sessions, debounced `findFiles`, commands; pure ranking model + tests),
  `AppSlots`/`ProvideAppSlots` (connection, offline, update, prompts, toast slots).
  `Routes`/`RouteContract` live in `Routes.kt`; foundation owns `MainActivity.kt` — request routes
  instead of editing it (see `PROGRESS.md` → "UI/UX redesign foundation").
- `ui/chat/ReviewPane.kt`: the wide chat's right-hand pane (Changes = embedded `DiffScreen`, File =
  embedded `FileViewerScreen` + Edit). MainActivity owns the layout: opening review hides the session
  list (`sessions.list` `PaneState`), then chat │ review (`chat.review`, sizedAtEnd) each keep ≥360 dp;
  a message diff opens this pane instead of pushing `Routes.DIFF`. ReviewPane needs `statusBarsPadding`.
  "Ask agent" and Android-share drafts live in `AppViewModel.draft` (+ `lastChat`/`createSession`;
  carries prepared attachments and a target `sessionId`), are consumed by `ChatScreen` into
  `ChatViewModel.prefill()`/`addPreparedAttachments()` and never auto-send.
- `ShareIntake.kt` (`MainActivity` `ACTION_SEND`/`ACTION_SEND_MULTIPLE` handling): shares text/chat
  `.txt`, images, and WhatsApp `.zip` exports. Manifest filters cover `text/plain`, `image/*`,
  `application/zip` (`SEND_MULTIPLE` for images). Shared URIs are copied to `cacheDir/media` under the
  temporary grant; caps 20 images / 16 MB each / 40 MB total, text 4 MB; zip `_chat.txt` becomes the
  composer draft and image entries become attachments (other media skipped). A parsed share opens
  `ui/shell/ShareTargetSheet` (sessions in the current folder + **New session**) before
  `MainActivity.deliverPrompt` sets the draft and opens the chosen chat.
- `ui/editor`: the code editor — CodeMirror 6 in a WebView (`EditorWebView`, same inline/size/version
  recipe as the xterm terminal; bundle built from `tools/editor-bundle/` with esbuild and committed to
  `assets/editor/`, never part of Gradle), `EditorViewModel` (activity-scoped tabs, saves, conflicts,
  git), `EditorScreen` (phone route), `CodeScreen` (Code tab; IDE layout ≥ 720 dp). Markdown preview:
  `EditorViewModel.preview` + `togglePreview()` (eye in the app bars), text via the existing
  `GetText`/`onText` bridge round trip refreshed 350 ms after `onChange` (200 KB cap), pane splits
  beside the editor at ≥ 720 dp and overlays it otherwise (`EditorCommand.Blur` clears the IME); the
  WebView stays composed. Raster images open as read-only image tabs (`EditorLanguage.IMAGE`,
  `EditorTab.isImage`, `EditorViewModel.openImage`) with `ImagePreview` overlaying the still-composed
  WebView, which is made non-interactive (`EditorWebView(interactive = false)` + Blur). Comment
  toggle and multi-cursor are CodeMirror commands driven from the accessory row / `__ocCommand`;
  `toggleComment` uses the language's `commentTokens` (JSON/plain have none, so it is a no-op). Open
  tabs, the active file and its cursor line persist per server+folder in SharedPreferences
  (`EditorWorkspace.kt`, 500 ms debounce) and restore on process start (including the empty-folder
  key for Server default); unsaved buffers are not restored. `ChatDock.kt` + an embedded `ChatScreen` put the real session chat in a
  Code side column (≥1000 dp, `Chat | Device`) or bottom-panel tab (720–999 dp); it shares the chat
  VM and must never move keyboard focus/IME/caret while streaming or resizing. The dock is **off by
  default** (`ServerStore.codeChatDock`): Settings → Appearance → "Agent chat in Code" enables it,
  the Code header toggle uses the custom `OcIcons.RightSidebar` icon (right column filled), and Ask
  agent opens the session chat instead when the dock is off. See PROGRESS.md "Code editor (Phase 1)"
  and "Phase 2 design".
- `helper/` (Node/TS, optional Mac daemon): pairing + bearer tokens, a `typescript-language-server`
  relay, Prettier/ESLint format-on-save and Metro (`helper/src/metro.ts`, one process per project root,
  owned by the helper) over one WebSocket. App side: `data/net/HelperClient.kt` (`HelperManager`,
  owned by `OpenCodeApp`; notifications go through one ordered queue), Settings → Mac helper, LSP
  wiring in `EditorViewModel`, Metro in `ui/editor/Metro.kt` (`MetroController` on `EditorViewModel.metro`,
  `MetroPanel` / `MetroSheet` / `MetroAction`), Beads in `helper/src/beads.ts` (`beads.list` /
  `beads.show` / `beads.setStatus` / `beads.create`, `bd` CLI spawns, `.beads` folder + validated
  id/status/priority/type required; comments failure is non-fatal) + `ui/beads/`, adb in
  `helper/src/adb.ts` + `ui/editor/Android.kt`
  (`AndroidController` on `EditorViewModel.android`: devices, build & run, logcat, emulators via
  `helper/src/emu.ts`), live screen in `helper/src/screen.ts` (scrcpy 5 relay) + `ui/editor/Screen.kt`
  (`ScreenController` on `EditorViewModel.screen`, MediaCodec decoder, `DeviceScreen`).
  Tests: `cd helper && npm test`. See `helper/README.md`.
- **Device MCP (agent testing):** `helper/src/mcp.ts` → `dist/mcp.mjs`, a stdio MCP server that
  reuses `adb.ts`/`emu.ts`/`sim.ts`: `devices`, `snapshot` (tree + PNG), `ui_dump`, `tap`/`long_press`/
  `pinch` (scrcpy control protocol)/`swipe`/`type_text`/`key`, `wait_for`, `logcat`/`crashes`,
  install/launch/build_and_run, window/
  rotate/theme/font presets, `webview_targets`/`webview_eval` (CDP into the editor and xterm pages).
  It is spawned by the MCP client per its config (not by `opcd-expose`), config in
  `~/.config/opencode/opencode.json(c)` as `device` pointing at the absolute `dist/mcp.mjs`.
  `helper/src/mock.ts` → `dist/mock.mjs` is a deterministic opencode 1.x server (fixtures, Basic auth,
  SSE) for tests; it has no `/pty`. `npm run build` builds helper + mcp + mock; the app's debug
  affordances are `OcTags` + debug-only `testTagsAsResourceId`, `app/src/debug/AndroidManifest.xml`
  (`oc://route/...` links → `ui/shell/DebugRoutes.kt`) and debug WebView debugging. See
  `helper/README.md` → "MCP (agents)".
- Terminal has **two renderers**, picked with the top-bar ⋮ and stored in `ServerStore.terminalRenderer`
  (`"xterm"` default / `"native"`):
  - `ui/terminal/TerminalScreen.kt` → `TerminalView` = the native Compose `Canvas` over
    `terminal/TerminalEmulator.kt`.
  - `ui/terminal/XtermTerminalView.kt` = a WebView over vendored **xterm.js** in
    `app/src/main/assets/terminal/` (MIT; `NOTICE.txt` has versions + hashes). The engine is
    **inlined** into `terminal.html` by `readSeed()` (never fetched as a subresource), only the
    optional font is served via `shouldInterceptRequest` from `res/font`, and the page is loaded
    **only on the first non-zero layout** — loading it while the view is 0×0 gives the page a
    **0-height layout viewport** (`innerHeight` looks right but `height: 100%` resolves to 0), so
    xterm fits to 1 row and the terminal looks blank forever. `#term` is `position: fixed` for the
    same reason. Diagnostics go to logcat tag `XtermTerminal` (`OC start …`/`OC first-write …`).
    Needs WebView Chromium 80+ — `MIN_WEBVIEW_CHROME` gates back to the native renderer otherwise.
    Kotlin keeps owning the socket; `TerminalViewModel` exposes `rawOutput: ReceiveChannel<String>`
    when in raw mode (`setRawMode`), buffers output until the page reports ready, and bumps
    `attachGeneration` per attach so the page can `__ocReset()` before the replayed stream.
  - `ui/terminal/TerminalKeys.kt` maps non-text hardware keys for the native renderer (see Gotchas);
    `rememberPhysicalKeyboard` (in `ui/common/HardwareKeyboard.kt`) focuses the terminal on open.
- OpenCode Go usage: `GET https://opencode.ai/zen/go/v1/usage` with `Authorization: Bearer <go key>`
  → `usage.{rolling,weekly,monthly}.{status,percent,resetsAt}`. **Not** on the local server — the app
  stores the user's Go API key (`ServerStore` `opencode_go_api_key`) and calls opencode.ai directly
  (`GoUsageClient`, `ui/settings/UsageViewModel.kt`). Poll-based; aggregate only.

## Conventions

- Kotlin, Jetpack Compose (Material3), dark + light themes. Colors in `ui/theme/Color.kt`, always via
  `OcTheme.colors` roles (editor roles: `textBody`, `lineNumber`, `accent`, `accentSoft`, `link`,
  `warning`, `errorText`/`errorBg`, `editorLine`, `popup`, `syntax.*`).
- Unit tests: `./gradlew :app:testDebugUnitTest`; `OC_IT=1` adds live round trips against `make serve`.
- Navigation: the five tabs (Code · Sessions · Beads · Terminal · Settings, `Routes.isTab`) crossfade;
  everything else uses standard push/pop slides (`Motion.MEDIUM` + `FastOutSlowInEasing` in
  `MainActivity`). Tabs are switched with `navigateTab` (Sessions is the root; other tabs replace each
  other with saved state). Don't set per-screen transitions unless a screen needs something different.
- Don't hard-code user-specific things (paths, hostnames, Tailscale IPs, passwords) in code or docs;
  use placeholders like `100.x.y.z` and `<your-password>`.
- No comments unless they explain a non-obvious decision.
- Chat renders a turn's parts in stream order: `turnBlocks` (`ChatTurnModel.kt`) keeps content where
  the model emitted it and collapses each consecutive tool/reasoning run into its own activity card;
  new part types render in `PartView` (`ChatTurns.kt`). Tool images (`state.attachments`, filled from
  V2 `state.content` file blocks by `ToolContent.kt`) render as thumbnails in `ToolCard`; the chat's
  top-bar **Media** action uses `sessionImages()` (`ui/chat/Media.kt`) for a per-session gallery +
  pager (`MediaUi.kt`, pinch/double-tap zoom), sharing the `RemoteImages` LRU loader with inline image
  parts. The grid/pager offer Save (SAF), Share (FileProvider temp in `cacheDir/media`) and Open message
  (scroll + highlight); `MediaBytes.kt`/`MediaFiles.kt` own decoding, caps and temp cleanup. The pager
  adds swipe-down dismiss at 1×, a thumbnail strip and Ask agent (attaches to the composer via the
  scoped media-ask queue). The pager lays out toolbar, image band and strip as separate rows so the
  chrome never covers the image. Composer image/file pickers are multi-select
  (`PickMultipleVisualMedia` / `OpenMultipleDocuments`) and go through `ChatViewModel.addAttachments`
  (ordered, deduped) for the multi-part send path. `ChatSearch.kt` (Ctrl+F) scans loaded messages and
  reuses the same reveal path for jumps.
  Settings → **MCP servers** (`McpServers.kt`) lists `/api/mcp` (2.x) or `/mcp` (1.x) status
  and error text per server, normalized in `data/net/McpStatus.kt`.
- **Redesign routes:** `git/{serverId}?path={path}` is a pushed `GitScreen` (file viewer's View
  changes action, Diff's Git tab). The Code bottom panel uses `TerminalPanel` and `GitPane`; chat
  runs `.2.2` extras through `ChatSlots.sessionStatus`/`sessionSheet`.
- Chat has slash-command support: input matching `/<name> args` where `<name>` is a known `/command`
  is routed to `session/{id}/command` (with the selected agent/model); otherwise it goes to `prompt_async`.
  Agent + model selectors are persisted **per session** via `ServerStore` (`session_selected_model` /
  `session_selected_agent`, keyed `"<serverId>|<sessionId>"`); picking one also updates the per-server
  value (`selected_model` / `selected_agent`), which remains the default for new sessions. The model
  value may carry a reasoning variant as `provider/model#variant`; V2 sends it as `Model.Ref.variant`
  on `/api/session/{id}/model` (both prompt and command turns), V1 strips it. The composer Reasoning
  chip uses `selectedModel ?: effectiveModelOption` (last assistant message) and shows the last
  assistant's `variant` while no model is explicitly picked; choosing a variant without one persists
  the effective model + that variant. Message `variant` is mapped from V2 `model.variant` (history and
  `session.step.started`).
- Chat message flow: SSE `message.part.updated` (with `delta` for text streaming) is patched
  incrementally in `ChatViewModel`; `message.updated`/`part.removed`/`message.removed`/`todo.updated`
  apply the same way. Fallback: debounced 400ms full refetch (`scheduleFullRefresh`), plus adaptive
  polling (3s while busy / 15s foreground / 60s background). A `send()` also re-fetches ~400ms later
  to pick up the persisted user message. Large sessions: `ChatTurnCache` (incremental grouping) and
  `SessionImagesCache` (incremental gallery) keep deltas cheap; history/cache decode runs off the main
  thread, and `ChatCache` stores the newest readable tail under Room's cursor limit. Chat entries are
  **not** 1:1 with messages — grouping drops invisible markers (`idle`, 2.x `model-switched` /
  `agent-switched`), so never reuse prefix entries by counting messages: match the boundary entry by
  key (a miscount reused a turn twice and crashed Compose on a duplicate lazy key). A 404 from the
  messages page means the session was deleted (here or on another device): `sessionMissing` stops
  polling and the hosts reset — the Code dock goes to New session, wide Sessions clears
  `selectedSession`, the pushed chat route pops. Never surface that as a load error.
- **Ask agent** and **incoming shares** funnel into `MainActivity`'s `promptAgent(serverId, text,
  attachments, notice)`: editor selection (CodeMirror `askAgent` → `EditorBridge.onAskAgent`; the
  accessory-row **Ask** key and ⋮ item), terminal (native long-press menu / xterm **Ask agent**), a
  diff file header's chat icon, the logcat toolbar **Ask**, and `ShareIntake.read()` from
  `ACTION_SEND`/`ACTION_SEND_MULTIPLE` (pending until an active server exists; shares go through
  `ShareTargetSheet` so the user picks a session or New session). Ask-agent entries auto-target: if a
  session is open it reuses `AppViewModel.lastChat`; otherwise it creates one for the current folder
  (tablet: select it in Sessions; phone: push CHAT).
- **Embedded terminal tabs:** `TerminalScreen(embedded = true)` draws a PTY tab strip (attach, kill,
  `+` shells) above the renderer. The top-level Terminal tab keeps its session list. `TerminalViewModel`
  is per Code nav entry, so tabs survive panel hide/show and rotation; switching reattaches and the
  server replays scrollback. `XtermTerminalView` reattaches when its page becomes ready (a rebuilt
  WebView starts empty — otherwise the panel looked blank until the shell printed).
- `formatTime`, diff line keys, and DTO defaults follow existing patterns — mirror, don't invent.
- Search/filter inputs use `ui/common/SearchField` (the Code "Go to file" pill look), not an
  `OutlinedTextField`. Agent/Model chips show the effective value from the last assistant message
  (`agent`/`mode` + provider/model resolved through the models list) when the session has no explicit
  override; keep the message byline on the same precedence.

## Gotchas

- **Background must not do live work unless notifications need it.** `MainActivity` forwards
  `ON_START`/`ON_STOP` to `AppViewModel.setForeground`; `watchPrompts`, `ChatViewModel` (SSE +
  polling) and `DiffViewModel` (session.diff) gate on it. The shared SSE stream then closes when the
  last subscriber leaves (or stays as the notification watcher's single stream). Any new screen that
  collects `/event` or polls must add the same gate, or it will keep the radio/CPU awake in the
  background. The connection watch slows to 5 min there; foreground return does an immediate check.
- Don't compute diff lines eagerly in composition: `DiffBody` renders one lazy item per file and
  computes its lines in `produceState` off the main thread, capped at 3,000 rows. Keep sticky
  headers by keeping the header + one line-block item per file.
- `CacheStore` has a 24 MB payload cap (oldest-first) on top of the 30-day prune; the outbox key is
  exempt. `Updater` clears `cacheDir/update` on process start (stale APK downloads).
- Editor/terminal font size is device-wide (`ServerStore.editorFontSize` / `terminalFontSize`) and
  applied live. `Modifier.pinchToZoom` watches the Initial pointer pass and consumes only two-finger
  gestures, so it is safe over WebViews and the native terminal; persist after the gesture, not per
  frame. xterm needs `__ocSetFontSize` + `fit()` so rows/cols follow.
- Terminal profiles live in `ServerStore` (JSON) and are local-only (env may hold secrets — never log
  the map or put it in notifications). Args are one-per-line (no shell parsing); `TerminalProfiles`
  owns validation and `-l` handling. `+` starts the default profile on tap, long-press opens the menu.
- Remote chat images go through `RemoteImages` (http/https only, no server auth, 10 MB / 24 MP caps,
  16 MB memory LRU + 32 MB disk cache under `cacheDir`). Never reuse the server's authenticated client
  for arbitrary image URLs. `ImagePager` freezes its list with `remember { images }` — the gallery is
  live and `rememberPagerState` keeps its first page count, so a shrinking list indexed past the end.
- Sketch attachments are PNGs in `cacheDir/sketch` exposed by the existing `FileProvider` (add paths to
  `file_paths.xml`). Delete the cache copy when the attachment leaves the composer; sweep >24 h files
  on open. Canvas state is not saveable across rotation (documented).
- File transfers use `FileWriter.writeBytes`/`readBytes` (16 MB `FileTransfer` cap, path-checked) and
  are separate from the editor's 2 MB text save. Uploads confirm the overwrite before using `force`;
  downloads use SAF `CreateDocument` and are byte-exact. `FileWriter.downloadTo` streams V2 files
  straight from `/api/fs/read` to the SAF output (no 16 MB memory cap; 1.x still uses the PTY path).
  Viewer downloads run app-scoped in `FileDownloads` with `FileDownloadService` (foreground dataSync
  service + progress notification) and show progress in the viewer; leaving the screen or backgrounding
  the app does not cancel them. The file long-press menu (**Download**, files only) reuses
  `rememberFileDownload` (`FileBrowserParts.kt`) → the same `CreateDocument` + `FileDownloads` flow,
  wired in both `ProjectFileTree` and the full `FilesScreen` (recent, listing, search results).
  **Copy path** (files and folders) copies the project-relative `node.path` and shows a toast.
- Content search goes through `search.content` on the helper (rg → git grep → grep, argument arrays,
  500 matches/200 files, 8 MB/15 s caps) and must send `search.cancel {token}` when the query changes
  or the VM clears. 2.x has no server route; show the helper-required state instead of "No results".
- Git changes: `GitChange.paths` includes both sides of a rename; always pass that list through
  `GitRunner.gitPaths()` (quote + unsafe-path check). Commit defaults to the index; `Stage all first`
  is the explicit add -A fallback. Discard must show the diff first.
- Notification permission actions carry only IDs/decision (no secrets) through an explicit
  non-exported receiver. It re-fetches pending permissions and checks request + session before
  replying; stale/offline falls back to opening the app. Do not put paths/credentials in the intents.
- **Compose `onPreviewKeyEvent` doesn't see keys while an AndroidView (editor/xterm WebView) has
  focus.** Hardware shortcuts are therefore routed at the activity: `MainActivity.dispatchKeyEvent`
  sends keys to the shared `ShortcutHost` first, and screens register with `OnAppShortcut`
  (`ui/common/KeyboardShortcuts.kt`, priority; newest wins on a tie). The Code layout's Ctrl+B/J/`
  shortcuts and the global F1 / Ctrl+1–5 / Ctrl+Tab handlers use it; Beads adds Ctrl+F/N/R; the editor's CodeMirror keymap,
  terminal.html's keydown handler and Compose `onPreviewKeyEvent` remain as fallbacks. Add new
  shortcuts there, not with a bespoke activity callback. `ServerStore.paneShortcuts` and
  `appShortcuts` (Settings → Appearance) disable the Code and tab sets for tmux. F1 is deliberately
  left to the Code/Terminal tabs (shell F-keys); use Ctrl+Shift+/ for help there.
- **Terminal hardware keys:** the xterm page handles them itself; the native renderer's hidden
  focus field routes non-text keys through `ui/terminal/TerminalKeys.kt` (arrows, Tab/Esc,
  Ctrl+letter as control bytes, F1–F12). Backspace is only generated when the field is empty —
  otherwise the field's own deletion would send it twice. `rememberPhysicalKeyboard` auto-focuses
  the terminal when a real keyboard is attached (without asking for the IME).
- `XtermTerminalView` must `vm.reattach()` on page ready: hiding the bottom panel destroys the WebView
  and the new page starts empty, so the PTY would look blank until new output arrived.
- **WebViews (editor, xterm) can paint their first frame outside their bounds.** Keep their pages'
  `html, body` background transparent (the WebView's own background is set from the app theme) and
  keep them `INVISIBLE` until the page reports ready — otherwise light mode flashes dark when Code opens.
- **HTML preview** (`ui/file/HtmlPreview.kt`) is its own WebView with **no JS bridge**: only
  `https://preview.local/...` is served, from the project via `FileWriter.readBytes` (path-checked,
  8 MB/asset, 10 s), every other http(s) request 404s, external links go to the browser. The main
  document is a `data:` URL, so `shouldInterceptRequest` must return null for non-http(s) schemes
  (returning 404 broke the document itself). Fullscreen hides the app + system bars and is
  `rememberSaveable` per path. V2 listings can hand the viewer an **absolute** file path;
  `previewAssetPath` maps the mirrored URL prefix back to `/…` so `FileWriter` can check it.
- **Code viewer width:** `CodeBody` sizes its column from the longest line (`charWidth * chars`). Compose
  packs a `Constraints` size into 31 bits shared by both axes (~262k px max fixed size), so the
  `Modifier.width` of a minified file crashed with `Can't represent a width of … in Constraints`. Past
  `MAX_CODE_COLUMN_PX` the column wraps (`codeColumnNeedsWrap`, `FileViewerLayoutTest`); keep any
  data-derived `Modifier.width/height` capped the same way.
- **Files tree/browser API:** `ProjectFileTree` is the published tree; `FilesScreen(compact = true)`
  delegates to it (CodeScreen is unchanged). Keep its parameters compatible. Create/rename/delete
  run through `FileOps` one-shot PTY scripts because neither API generation has a route; names are
  validated by `FileOpsScripts` (`..`, separators, NUL/CR/LF, 255 chars) and every path still goes
  through `EditorFiles.resolve`. Uploads stay at `FileTransfer.MAX_BYTES` (16 MB); viewer downloads
  stream without that cap on V2. Content search keeps the helper caps (200 files / 500 matches / 8 MB / 15 s).
- `Segmented` segments must not use `fillMaxHeight()`: in a full-height parent the row then takes
  the whole screen (this broke Diff's Changes/Git tabs). Keep the track at a 48 dp `heightIn`; the
  `ShellUiTest` guards it.
- **Keep `AppViewModel.init` after every property it touches.** `viewModelScope.launch` runs on
  `Main.immediate`, so a coroutine can resume before later fields initialize; the notification
  readiness write crashed fresh installs when init was above those properties.
- kapt: a `private` nested class inside a `private companion object` breaks stub generation
  ("duplicate class"); use top-level `internal` declarations.
- A property named `android` (e.g. in a ViewModel) shadows the `android.*` package in that class — use
  imports instead of fully-qualified `android.net…` names there.
- opencode 2.x live events (`/api/event`) are mapped to the app's 1.x-style events in
  `data/net/V2LiveEvents.kt` (text/reasoning deltas, tool calls, steps) and `data/net/V2EventMap.kt`
  (status + permission/form events); see the `opencode-api` skill. V2 payload quirks: `permission.replied`
  carries `data.requestID` (not `id`) and `form.created` nests the form under `data.form` — misreading
  either leaves prompts answered on one device stuck on the other devices' screens.

- **prism4j 2.0.0 bundles only:** markup, clike, css, javascript, java, kotlin, python, go, c, cpp,
  csharp, dart, swift, sql, json, yaml, markdown, git, groovy. Adding a language means it must be in
  the ported list AND in `@PrismBundle(include = [...])` (`ui/common/CodeHighlighter.kt`).
  Annotation element is `include` (not `includes`).
- `org.jetbrains:annotations-java5` is excluded from prism4j to avoid classpath dupes (app/build.gradle.kts).
- Version set is deliberately pinned: AGP 8.13.0 / Gradle 8.13 / Kotlin 2.2.20 / compose-bom 2025.09.00.
  Don't bump blindly — the prism4j exclusion and kapt setup are sensitive.
- Release signing: real keystore only if `keystore.properties` exists (gitignored); CI injects it from
  secrets. Otherwise release falls back to the debug key so the APK is installable.

## Layouts by screen width

- **Phone (< 720 dp wide):** bottom bar (`AppBottomBar`), one screen at a time, detail screens are
  pushed routes.
- **Wide (≥ 720 dp: tablets, landscape phones):** `MainActivity` draws one `AppNavRail` beside the
  `NavHost` for tab destinations and provides `LocalNavRail = true`, which makes `AppBottomBar` render
  nothing (labels on the rail when the screen is ≥ 480 dp tall). Sessions │ chat and Files │ preview
  use `WideTwoPane`; Code uses the IDE layout (`CodeScreen.WideCode`: tree │ editor + bottom panel,
  plus a chat/device column at ≥ 1000 dp when the dock is enabled; the bottom panel starts closed
  with only its tab strip visible, and opens at the last-used panel).
- **Resizable panes:** every wide split goes through `ui/common/SplitPane.kt` — `rememberPaneState(key,
  default, min, max)` (size + visible, saved in the `pane_layout` SharedPreferences per key and
  orientation) and `HorizontalSplit` (drag divider, double-tap reset, drag closed to hide, edge to
  show). Vertical panels use `Modifier.verticalResize`. Add a new split the same way.
- Single-column screens on wide displays (Settings, server list) use `Modifier.readableWidth()`
  (≤ 760 dp, centered).
- Check new UI at phone width, tablet landscape (Medium Tablet AVD, 1280×800 dp) and a 7" tablet
  (960×600 dp); see the `verify-on-device` skill.

## Offline mode and connection diagnosis

- `data/net/ConnectionDoctor.kt` explains *why* a server doesn't answer (phone offline, Tailscale off,
  Mac unreachable, opencode stopped, wrong password, name not found) from cheap checks plus a TCP probe;
  `AppViewModel` runs it while offline and re-checks on network changes. `OfflineBanner` shows it.
- Screens save what they load in `CacheStore` (Room key/json; keys like `sessions:<server>:<dir>`,
  `messages:<server>:<session>`, `diff:…`, `ls:…`, `file:…`; pruned after 30 days) and fall back to it
  with `SavedCopyNote` when the server can't be reached.
- `data/cache/Outbox.kt` queues prompts typed while offline (on disk) and sends them in order when the
  health check or the chat stream reconnects; a network error stops the flush, an HTTP error marks the
  item failed (Retry/Delete in the chat).

## CI

`.github/workflows/build.yml`: runs **only on tag `v*`** (or manual dispatch) — `assembleRelease` +
GitHub Release with the APK. Plain pushes to `main` do NOT trigger CI.
Optional real signing via secrets: `ANDROID_SIGNING_KEY_BASE64`, `ANDROID_SIGNING_STORE_PASSWORD`,
`ANDROID_SIGNING_KEY_ALIAS`, `ANDROID_SIGNING_KEY_PASSWORD`.

## Testing against a real server

```bash
make serve                       # background opencode server on :4199 (password "secret")
curl -u opencode:secret http://127.0.0.1:4199/session
curl -u opencode:secret http://127.0.0.1:4199/file/content?path=settings.gradle.kts
```
(Note: this shell is zsh — no word-splitting on unquoted vars; pass curl args literally.)

## Status / next ideas

- Done: incremental SSE part patching, adaptive power-aware polling, todos panel, agent/model
  switcher + reasoning-variant chip (per session, with the last pick as the default for new sessions), copy message, session
  status dots, rename, per-message
  model/tokens/context/cost meta, session totals, queued indicator, slash commands, per-message diff,
  project search (`/find` + `/find/file`), offline cache (Room), local notifications (foreground
  watch service, toggle in Servers screen), **OpenCode Go plan usage in Settings**, shortened project
  paths (`ui/common.shortenPath`), chat follow-tail that never yanks you away while reading old
  messages (send always snaps to bottom via `scrollToBottomSignal`), terminal clipboard (paste button
  + long-press copy of visible/whole scrollback, `TerminalEmulator.linesText`), terminal scroll
  smoothness (row layout cache + off-main PTY parsing + serialized emulator reads; `verticalScroll`
  with fling and a follow-tail that never yanks you up, plus an exact canvas viewport so the prompt
  isn't clipped; keyboard resize scrolls rows through scrollback instead of dropping them),
  **Beads kanban tab** (current project's `.beads` via the Mac helper: status columns, dependency
  blockers, priority/labels/assignee, filter, detail status moves with `--if-status` guard, new ticket,
  cached last board, foreground-only 10 s refresh; helper `beads.*` methods),
  connection status chip
  in the Sessions/Chat app bars (`ConnectionIndicator` + `AppViewModel.connection`, `/global/health`
  every 30 s), new-session auto-navigate (`createSession` → `onChat` opens the created session),
  multi-select image/file attachments from the phone (inline images; tap for fullscreen pinch-zoom;
  viewer toolbar/thumbnail strip outside the image band), V2 user
  attachment mapping (`files:[{data,mime,source,name?}]` → `Part(type="file")`), **tablet physical
  keyboard support** (focus rings + Tab/arrow navigation, Ctrl+1–5/Ctrl+Tab tabs, Sessions
  Ctrl+F/N/R, Beads Ctrl+F/N/R, Chat Ctrl+Enter/Esc, F1/Ctrl+Shift+/ cheat sheet, native terminal control bytes/F-keys,
  keyboard auto-focus, `Tab shortcuts` setting).
  SSE events are filtered by `sessionID` (`ChatViewModel.isOwnSession`) — the directory-scoped stream
  carries every session in the folder, so unfiltered patching glitched the open chat.
- Chat header shows session totals using the TUI's exact formula (`packages/tui/src/feature-plugins/sidebar/context.tsx`):
  tokens = last assistant message `input + output + reasoning + cache.read + cache.write`;
  % = tokens / model context limit; $ = `session.cost`.
- Remaining ideas: remote `http(s)` image parts (only `data:` URLs render inline), share-session
  links, LazyColumn line virtualization for very large files, WorkManager/notification fallback
  instead of a foreground service, configurable shortcut bindings and an app-wide command palette.
- Verified against opencode 1.18.31 live server (sessions, messages, prompt_async, command, diff,
  SSE, file list/content, find/find-file, provider/agent lists) **and opencode 2.0.26** (V2 `/api/*`
  surface: auto-detect, sessions + directory filter, projects, vcs branch, chat load/render/send +
  SSE, agents/models/commands, fs list/read/find, pty create/shells/ticket/websocket, session diff
  patch). V2-only gaps: todos, content grep, share links (removed server-side).

<!-- BEGIN BEADS INTEGRATION v:1 profile:minimal hash:46cd31e7 -->
## Beads Issue Tracker

This project uses **bd (beads)** for issue tracking. Run `bd prime` to see full workflow context and commands.

### Quick Reference

```bash
bd ready              # Find available work
bd show <id>          # View issue details
bd update <id> --claim  # Claim work
bd close <id>         # Complete work
```

### Rules

- Use `bd` for ALL task tracking — do NOT use TodoWrite, TaskCreate, or markdown TODO lists
- Run `bd prime` for detailed command reference and session close protocol
- Use `bd remember` for persistent knowledge — do NOT use MEMORY.md files

**Architecture in one line:** issues live in a local Dolt DB; sync uses `refs/dolt/data` on your git remote; `.beads/issues.jsonl` is a passive export. See https://github.com/gastownhall/beads/blob/main/docs/core-concepts/sync-concepts.md for details and anti-patterns.

## Agent Context Profiles

The managed Beads block is task-tracking guidance, not permission to override repository, user, or orchestrator instructions.

- **Conservative (default)**: Use `bd` for task tracking. Do not run git commits, git pushes, or Dolt remote sync unless explicitly asked. At handoff, report changed files, validation, and suggested next commands.
- **Minimal**: Keep tool instruction files as pointers to `bd prime`; use the same conservative git policy unless active instructions say otherwise.
- **Team-maintainer**: Only when the repository explicitly opts in, agents may close beads, run quality gates, commit, and push as part of session close. A current "do not commit" or "do not push" instruction still wins.

## Session Completion

This protocol applies when ending a Beads implementation workflow. It is subordinate to explicit user, repository, and orchestrator instructions.

1. **File issues for remaining work** - Create beads for anything that needs follow-up
2. **Run quality gates** (if code changed) - Tests, linters, builds
3. **Update issue status** - Close finished work, update in-progress items
4. **Handle git/sync by active profile**:
   ```bash
   # Conservative/minimal/default: report status and proposed commands; wait for approval.
   git status

   # Team-maintainer opt-in only, unless current instructions forbid it:
   git pull --rebase
   bd dolt push
   git push
   git status
   ```
5. **Hand off** - Summarize changes, validation, issue status, and any blocked sync/commit/push step

**Critical rules:**
- Explicit user or orchestrator instructions override this Beads block.
- Do not commit or push without clear authority from the active profile or the current user request.
- If a required sync or push is blocked, stop and report the exact command and error.
<!-- END BEADS INTEGRATION -->

<!-- BEGIN BEADS CODEX SETUP: generated by bd setup codex -->
## Beads Issue Tracker

Use Beads (`bd`) for durable task tracking in repositories that include it. Use the `beads` skill at `.agents/skills/beads/SKILL.md` (project install) or `~/.agents/skills/beads/SKILL.md` (global install) for Beads workflow guidance, then use the `bd` CLI for issue operations.

### Quick Reference

```bash
bd ready                # Find available work
bd show <id>            # View issue details
bd update <id> --claim  # Claim work
bd close <id>           # Complete work
bd prime                # Refresh Beads context
```

### Rules

- Use `bd` for all task tracking; do not create markdown TODO lists.
- Run `bd prime` when Beads context is missing or stale. Codex 0.129.0+ can load Beads context automatically through native hooks; use `/hooks` to inspect or toggle them.
- Keep persistent project memory in Beads via `bd remember`; do not create ad hoc memory files.

**Architecture in one line:** issues live in a local Dolt DB; sync uses `refs/dolt/data` on your git remote; `.beads/issues.jsonl` is a passive export. See https://github.com/gastownhall/beads/blob/main/docs/core-concepts/sync-concepts.md for details and anti-patterns.
<!-- END BEADS CODEX SETUP -->
