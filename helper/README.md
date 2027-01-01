# OpenCode Mobile helper (Mac)

Optional companion for the OpenCode Mobile app. opencode gives the app files, terminals and sessions;
the helper adds what opencode doesn't:

| Built | Feature |
|---|---|
| ✅ | **Pairing** — the phone shows a 4-digit code, the Mac asks you to Allow it |
| ✅ | **TypeScript language server** in the editor — completions, errors, hover, go to definition, project-wide rename, find references |
| ✅ | **Project content search** — ripgrep (git grep/grep fallback), case and glob filters, capped results, cancellable |
| ✅ | **Beads kanban** — list a project's tickets (`bd list` + `bd blocked`), full detail (`bd show` + `bd comments`), move a ticket's status with an optional guard, create a ticket |
| ✅ | **Format on save** — Prettier (the project's own version and config), then `eslint --fix` when the project has ESLint |
| ✅ | **Metro** — start / stop / reload for React Native and Expo projects, live logs with errors highlighted |
| ✅ | **Android** — the Mac's adb devices, wireless pair/connect, build & run on a device, logcat |
| ✅ | **Device screen** — live H.264 view of any adb device (scrcpy) with touch and Back/Home/Recents/Dev menu |
| ✅ | **Emulators** — list the Mac's AVDs, start (through `avdslim` when installed) and stop them |
| ✅ | **iOS simulators** — list, start (slim or stock through `simslim` when installed, else `simctl`), stop; build & run (`expo run:ios` / `react-native run-ios`); the simulator's log; live screen with touch (idb) |
| ✅ | **Device MCP (agents)** — a stdio MCP server so an agent can list devices, read the a11y tree, screenshot, tap/type, set tablet window presets, build & install, and evaluate JS in the editor/terminal WebViews; see [MCP (agents)](#mcp-agents) |
| ✅ | **Mock opencode server** — a deterministic 1.x API (`dist/mock.mjs`) for app/device smoke tests: Basic auth, canned sessions/messages/diff, SSE replies |

The app only shows these features when the helper answers; everything else works without it.

## Run it

Requires Node 20+ and Tailscale on the Mac (the helper binds to the Mac's Tailscale IP, so it's
reachable from your tailnet but not from the local network).

```bash
cd helper
npm ci
npm start
```

Then in the app: **Settings → Mac helper → Pair**. The phone shows a code; a dialog on the Mac shows
the same code — press **Allow**. (No GUI session, e.g. over ssh? The terminal asks `y/N` instead.)
After that the phone reconnects on its own whenever the helper is running.

The Beads board additionally needs the Beads CLI (`bd`) on the Mac's `PATH`, and the selected project
must already contain a `.beads` directory (`bd init`). It is not installed by the helper; the board
shows `bd`'s own error (for example a schema mismatch) when a call fails.

Optional tools (each feature appears in the app only when its tool is found):

| Tool | Enables |
|---|---|
| `adb` (Android platform-tools / Android Studio) | Android devices, Run, Logcat |
| `brew install scrcpy` | Live device screen |
| Android emulator (Android Studio) | Start/stop emulators |
| `avdslim` on PATH (e.g. Homebrew) | Low-memory emulator starts + slimming |
| Xcode (with an iOS simulator runtime) | iOS simulators, Run on them, their log |
| `brew install mobai-app/tap/simslim` | Slim iOS simulators (~4× less memory) |
| `brew install facebook/fb/idb-companion` | Live iOS simulator screen with touch |

Options: `--port 4097` (default), `--host <ip>` (repeatable; default = Tailscale IP + 127.0.0.1).

```bash
node dist/helper.mjs devices          # list paired phones
node dist/helper.mjs revoke <id|name> # unpair one
```

### Start it at login (optional)

Build once (`npm run build`), then save this as
`~/Library/LaunchAgents/dev.opencode.mobile.helper.plist` — replace the two paths with `which node`
and the absolute path of this folder's `dist/helper.mjs`:

```xml
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>dev.opencode.mobile.helper</string>
  <key>ProgramArguments</key>
  <array>
    <string>/opt/homebrew/bin/node</string>
    <string>/Users/you/opencode-android-app/helper/dist/helper.mjs</string>
  </array>
  <key>EnvironmentVariables</key>
  <dict><key>PATH</key><string>/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin</string></dict>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
  <key>StandardOutPath</key><string>/tmp/opencode-mobile-helper.log</string>
  <key>StandardErrorPath</key><string>/tmp/opencode-mobile-helper.log</string>
</dict>
</plist>
```

```bash
launchctl load ~/Library/LaunchAgents/dev.opencode.mobile.helper.plist     # start now + at login
launchctl unload ~/Library/LaunchAgents/dev.opencode.mobile.helper.plist   # stop
```

The `PATH` entry lets the helper find `tailscale`, `scrcpy` and `avdslim` from Homebrew; `adb` and the
emulator are found in `~/Library/Android/sdk` either way. Pairing dialogs still appear on screen.

## MCP (agents)

`dist/mcp.mjs` is a separate **stdio MCP server** (no ports, no pairing) that lets an agent drive the
Mac's Android devices/emulators and iOS simulators directly: inspect the accessibility tree, screenshot,
tap/type, set tablet window presets, install, build & run. It uses the same `adb` / `simctl` / avdslim
detection as the helper, so start emulators with either one.

```bash
cd helper
npm run build            # dist/helper.mjs + dist/mcp.mjs
node dist/mcp.mjs        # stdio; stdout is the protocol, diagnostics go to stderr
```

Register it in `~/.config/opencode/opencode.json(c)` (absolute path; restart the agent afterwards):

```jsonc
{
  "$schema": "https://opencode.ai/config.json",
  "mcp": {
    "device": {
      "type": "local",
      "command": ["node", "/Users/you/opencode-android-app/helper/dist/mcp.mjs"],
      "enabled": true
    }
  }
}
```

Tools (`serial` defaults to the only connected device; Android serials and simulator UDIDs both work):

| Tool | What it does |
|---|---|
| `devices` | Android devices (serial, state, model, usb/wifi/emulator) + iOS simulators (UDID, state, name, runtime) |
| `snapshot` | One call: compact tree (bounds in dp, `maxNodes` 200) **and** PNG (`maxWidth` 720) |
| `ui_dump` | Tree only; `selector` keeps matching nodes + ancestors, `maxNodes` caps output |
| `screenshot` | PNG only, `maxWidth` 720 |
| `tap`, `long_press` | Resolve exactly one node; 0/2+ fails with a candidate list. Reports the focused window after the tap |
| `swipe` | `from`/`to` (point or selector) or `direction` up/down/left/right, `duration` |
| `pinch` | Two-finger pinch around `center` (px, default screen centre): `startDistance` → `endDistance` (px, default 200 → 600; spreading zooms in), `angle` (default 0 = horizontal), `durationMs` (50–5000, default 300). Goes through a control-only scrcpy server because `adb input` has no multi-touch, so it works on emulators and USB phones; needs scrcpy on the Mac |
| `type_text` | `adb input text` with shell escaping; newlines/tabs are rejected (use `key enter`) |
| `key` | back, home, enter, tab, esc, delete, arrows, `ctrl+a…z/0-9`, `f1…f12` |
| `wait_for` | Polls the tree every 500 ms for a selector (or its disappearance with `gone`) |
| `logcat`, `crashes` | Bounded log tail filtered by tag/level/sinceMs; FATAL/ANR blocks + process deaths |
| `emulator_list`, `emulator_start`, `emulator_stop` | AVDs, boot to `sys.boot_completed=1` (180 s), graceful stop |
| `sim_list`, `sim_start`, `sim_stop` | iOS simulators via simslim/simctl |
| `install` | `adb install -r -t` / `simctl install`; returns Success/Failure + reason |
| `launch` | `am start -W` (launch time + focused window) / `simctl launch`; `activity`, `route`, `extras` |
| `stop_app`, `clear_data`, `grant` | `am force-stop` / `pm clear` / `pm grant` (simulator: terminate only) |
| `set_window` | Presets `phone` 411×891, `tablet7` 960×600, `tablet10` 1280×800 (density 160, so px = dp) or explicit `widthDp`/`heightDp`/`density`; reports effective dp **and** the 720/1000 breakpoint; `reset` restores |
| `rotate`, `dark_mode`, `font_scale` | user_rotation + auto-rotate off/on, `cmd uimode night`, `settings put system font_scale` |
| `build_and_run` | Detects Gradle / Expo / React Native, streams a capped log, installs a produced APK and launches `appId` |
| `webview_targets` | Debug WebViews over CDP: CodeMirror/xterm pages with title, URL and an enriched label (`editor`/`terminal`); resolves the pid, ephemeral `adb forward` removed afterwards |
| `webview_eval` | `Runtime.evaluate` in one WebView (`url` substring or label, required when several pages are open); `awaitPromise`, 8k result cap, thrown errors come back as an Exception description |

**Selectors.** A bare string matches `text` (case-insensitive substring). Objects: `{"text": "Send"}`,
`{"desc": "Search"}`, `{"id": "oc.composer.send"}` (resource-id **suffix**, so the package prefix is
optional), `{"point": {"x": 12, "y": 34}}`, or several keys together (AND). An empty match is an error;
`tap`/`long_press` also refuse 2+ matches and print the candidates with their tap coordinates.

**Compose `testTag` caveat.** Compose exposes `testTag` as a resource-id only when the app sets
`Modifier.semantics { testTagsAsResourceId = true }`. This repo's debug builds do (via `OcTags`), so
`#oc.composer.send`-style ids appear there; a release build has no such ids — use text/content-desc.

**iOS simulators** have no accessibility-tree, touch, keyboard or logcat API in `simctl`. `devices`,
`sim_list`/`sim_start`/`sim_stop`, `install`, `launch`, `stop_app`, `screenshot` and `dark_mode` work;
`snapshot`/`ui_dump`, `tap`, `swipe`, `key`, `type_text`, `logcat`/`crashes`, `set_window`, `rotate`,
`font_scale`, `clear_data` and `grant` answer "not supported on iOS simulator" instead of pretending.
`launch` on a simulator ignores `extras`/`route` and says so.

**Bounds.** Every device call has a timeout (10 s default; boot 180 s, install 180 s, build 15 min by
default) and a maxBuffer; a timeout kills the process and the error names the tool, serial and command.
Trees are capped (200 nodes default), logcat is a filtered tail (never the whole buffer), screenshots are
downscaled with macOS `sips` (if it's missing the full-size PNG comes back with a note). `build_and_run`
refuses while another build for the same project root is running, including the app's Run tab (lock file
under `$TMPDIR/opencode-mobile-helper`). `launch --route` builds an `oc://` VIEW intent; deep links ship
in a later phase, so an unresolved route falls back to the plain activity and says so.

**WebViews (CDP).** Debug builds expose `webview_devtools_remote_<pid>`; `webview_targets`/`webview_eval`
forward `tcp:0` to it and always run `adb forward --remove` in a `finally`. The editor and terminal load
their page with `loadDataWithBaseURL`, so `/json` reports `about:blank` with no title; the tools
fingerprint `.cm-content` / `#term`, use the page's `location.href` (`https://editor.local/`,
`https://terminal.local/`) and match `url` against the labels "CodeMirror editor" / "xterm terminal" too.
A release build has no socket: the tool says to enable a debug build (forward still removed).

## Mock opencode server

`dist/mock.mjs` is a deterministic in-memory stand-in for an opencode **1.x** server, for app/device
smoke tests without a real opencode. One project at `/mock/project`, two sessions, a user + assistant
message pair (text, reasoning, tool call), a two-file diff with full before/after contents, todos,
agents/providers/commands and an SSE `/event` stream. Nothing is written to disk.

```bash
cd helper
npm run build
node dist/mock.mjs --port 4199 --password secret          # 127.0.0.1 by default
node dist/mock.mjs --host 0.0.0.0 --port 4199 --password secret   # reachable from the tailnet
```

Auth is HTTP Basic: user `opencode`, password `--password`. `GET /api/info` answers 404 so the app's
protocol probe resolves to 1.x. A `POST /session/{id}/prompt_async` records the prompt and streams a
fixed assistant reply over `/event` (`message.part.updated` deltas + `message.updated` + `session.idle`).
Routes: `/global/health`, `/project`, `/project/current`, `/path`, `/vcs`, `/session` (GET/POST),
`/session/{id}` (GET/PATCH), `/session/status`, `/session/{id}/message` (GET/POST), `/session/{id}/prompt_async`,
`/session/{id}/command`, `/session/{id}/diff`, `/session/{id}/todo`, `/session/{id}/abort`, `/file`,
`/file/content`, `/agent`, `/provider`, `/command`, `/event`.

From an emulator, either point the app at `http://10.0.2.2:4199` or run
`adb reverse tcp:4199 tcp:4199` and use `http://127.0.0.1:4199` with password `secret`. Request bodies
are capped at 64 KB, streams stop on abort, and the process never logs the password or prompt text.

## Security

- Every WebSocket needs `Authorization: Bearer <token>`. Tokens are 32 random bytes, issued only after
  you press Allow on the Mac, and stored hashed (SHA-256) in
  `~/.config/opencode-mobile-helper/devices.json` (mode 600). Neither the token nor the pairing code
  is written to the helper's log; the code only appears in the Mac dialog (or the terminal prompt).
- **Unpair** in the app sends `pair.revoke` over the authenticated socket, so the Mac's device list
  drops the phone as well. Revoking from the Mac (`revoke <id|name>`) makes the app's next connection
  401 and it asks to pair again.
- Only one pairing request can wait at a time, so nobody on the network can stack up dialogs.
- A paired phone can start a language server, run Prettier/ESLint, and start Metro (the project's own
  `expo` / `react-native` CLI from `node_modules/.bin`, else `npx --no-install`) in folders it names
  (absolute, existing, never `/`); format paths must stay inside that folder. Beads calls require an
  existing `.beads` folder, spawn `bd` with an argument array (never a shell), and accept only
  validated ids/statuses/priorities/types. Treat pairing like giving that
  phone your terminal — which the app already has through opencode.
- `OC_HELPER_AUTO_APPROVE=1` skips the dialog for automated tests and is ignored unless the helper
  listens on 127.0.0.1 only.

## Protocol (v1)

```
GET  /helper/info                    → { name, version, hostname, protocol, features }
POST /helper/pair/start {device}     → { requestId, code }
POST /helper/pair/wait  {requestId}  → { token, deviceId } | 403 denied | 408 nobody answered
WS   /helper/ws   Authorization: Bearer <token>
     → { id?, method, params }       ← { id, result } | { id, error: { message } }
     ← { method, params }            (notifications)

lsp.start {root} → {session}         spawns typescript-language-server --stdio in root
lsp.send  {session, message}         raw JSON-RPC to the server
lsp.stop  {session}
pair.revoke → {removed}              the calling phone unpairs itself (its token is deleted here)
format    {root, path, text} → {text, changed, steps[], warnings[]}
search.content {root, query, glob?, caseSensitive?, maxResults?, token} → {engine, matches:[{file,line,column?,text}], truncated, files}
search.cancel  {token}             kills the in-flight rg/git-grep/grep child
beads.list     {root}              → {issues: bd list --json --all --limit 0 rows, blockedBy: {id: [blockerId]}, fetchedAt}
beads.show     {root, id}          → {issue: bd show --json row, comments: bd comments --json rows, commentsError?}
beads.setStatus {root, id, status, from?} → {ok: true}   runs `bd update <id> --status <status> [--if-status <from>] --json`
beads.create   {root, title, description?, priority?, type?} → {id}   runs `bd create --json --title …`
adb.devices                → {adb, devices: [{serial, state, model, transport}]}
adb.pair    {host, port, code} / adb.connect {host, port} / adb.disconnect {serial} / adb.reverse {serial, port?}
adb.qrStart → {id, name, password, payload, state: "waiting"}   (feature "adbqr"; payload = WIFI:T:ADB;S:<name>;P:<password>;;)
  ← adb.qr {id, state: pairing|connecting|connected|failed|cancelled, address?, serial?, message?}
adb.qrCancel {id}          (also cancelled when the connection closes; one QR pairing per connection)
run.status  {root, tail?}  → {state, command, serial, errors, detected, detectError, detectedIos, detectIosError, lines[]}
run.start   {root, serial} → status   (expo run:android | react-native run-android | ./gradlew installDebug;
                                       a simulator UDID as serial → expo run:ios | react-native run-ios)
run.stop    {root}         → status
logcat.start {serial, mode: app|errors|all} → {id}     logcat.stop {id}   (a UDID → the simulator's os_log)
emu.list                   → {avds: [{name, serial}], avdslim, emulator, starting[]}
emu.start   {avd, headless?, cold?, ram?, slim?} → {avd, state, via}   emu.stop {serial}
sim.list                   → {sims: [{udid, name, runtime, state, booted, slim, memory}], simslim, xcode, starting[]}
sim.start   {udid, slim?, window?} → {udid, name, state, via}   sim.stop {udid}
screen.start {serial, maxSize?, bitRate?, maxFps?} → {width, height, deviceName}   (a UDID → idb)
screen.input {action, pointer, x, y, w, h} | {key: back|home|recents|menu|power}
screen.resize {width, height}    screen.stop
metro.status {root, tail?} → {state, kind, command, port, errors, detected, detectError, lines[]}
metro.start  {root, port?} → status   (port 8081 by default; detects Expo vs React Native)
metro.stop   {root}        → status
metro.reload {root}        → {via: "http" | "stdin"}
ping
notifications: lsp.message {session, message}, lsp.exit {session, code},
               metro.log {root, line: {seq, level, text, frame?}, replace},
               metro.status {root, state, …},
               run.log {root, line}, run.status {root, state, …},
               logcat.lines {id, lines: [{level, text}], skipped}, logcat.exit {id, code},
               emu.log {avd, text}, emu.status {avd, state, via, message},
               sim.log {udid, name, text}, sim.status {udid, name, state, via, message}, screen.end {reason}
binary frames (screen): [kind:1][ptsMicros:8][h264]   kind 1 config, 2 frame, 3 key frame
```

**Device screen** needs Homebrew's `scrcpy` (the helper uses its `scrcpy-server`, no extra npm
package). It speaks scrcpy 5's stream format: after the codec id, 12-byte *session* packets (bit 63:
flags, width, height — also on rotation) and media packets with bit 62 = config, bit 61 = key frame.
**Emulators** use `avdslim` when installed (`start <avd>` always named; `stop` with stdin closed so its
"save a Golden Snapshot? [y/N]" prompt takes the default), else the SDK `emulator`.

**iOS simulators** need Xcode (`xcrun --find simctl` must work; the helper then advertises `ios`).
`sim.list` reads `simctl list devices available -j` (iOS runtimes only — no watch/TV), and for booted
ones asks `simslim list --json --booted` whether they're slim (it can only tell while they run) and
their memory. Start with `slim` → `simslim on <udid>` (reconfigures while off, boots slim); without →
`simslim off <udid>` then `simslim boot` (stock); no simslim → `simctl boot` + `bootstatus -b`.
`window` opens Simulator.app on it. Stop → `simslim shutdown` / `simctl shutdown`, checked against
the list. Build & run with a UDID runs `expo run:ios --device <udid> --no-bundler` or
`react-native run-ios --udid <udid> --no-packager` (no `adb reverse`: the simulator shares the Mac's
localhost; `LANG` defaults to UTF-8 for CocoaPods). The log is `simctl spawn <udid> log stream
--style compact` with a predicate — App JS: `subsystem == "com.facebook.react.log"` or the app's
errors; Errors: errors/faults from processes in an installed app bundle; All: everything those
processes log — preceded by the last 5 minutes from `log show`, compacted to `HH:MM:SS L Process: …`.
**Simulator screen** (feature `simscreen`, when `idb_companion` is found): `screen.start` with a UDID
runs `idb_companion --udid <udid> --grpc-domain-sock <tmp>.sock --terminate-offline true` (one per
stream, killed on stop) and talks gRPC to it with `@grpc/grpc-js` and `proto/idb.proto` (the subset of
idb's protocol the helper uses — describe, hid, video_stream — field numbers unchanged). Video:
`video_stream` H.264 at `scale_factor = maxSize / longest side`, `avg_bitrate = bitRate`; each message
is one access unit, split into a config packet (SPS + PPS, only when they change) and a frame (kind 3
with an IDR slice), so the app's decoder is the same as for scrcpy; back-pressure pauses the gRPC
stream. Input goes over one long-lived `hid` stream, in points (`describe` gives the point size): touch
down/move = `press DOWN` at the point, up = `press UP`, one finger (the first pointer). Keys: `home` →
HOME button, `recents` → HOME twice 120 ms apart (the app switcher — a swipe from the bottom edge over
HID only scrolls the app), `back` → a drag in from the left edge, `menu` → `shake` (React Native's dev
menu). Measured against AXe's JPEG stream (Xcode 27, iPhone 17 sim): a screen change reached idb's
stream 220–490 ms after the trigger vs 600–670 ms for AXe, and a static screen costs ~0–40 KB/s vs
~1.1 MB/s.

**Android** needs adb (Android platform-tools; found via `ANDROID_HOME`, `~/Library/Android/sdk`,
Homebrew or PATH) — without it the helper doesn't advertise `adb` and the app hides the panel. Build &
run belongs to the helper (a 4G drop doesn't cancel a Gradle build) and runs `adb reverse tcp:8081`
first so the app reaches Metro. Logcat streams belong to the phone connection, start with the filtered
backlog (`logcat -d`), then stream live in 250 ms batches (max 300 lines; the rest are reported as
skipped). Wireless debugging is Android 11+ and Wi-Fi only on the phone: pair once with the 6-digit
code, then connect to the IP:port the phone shows. Or with a QR code (`adb.qrStart`): the helper makes
a service name (`opencode-` + 8 characters) and a 12-character password from an alphabet without
`;:,"\`, the app shows them as a QR code, and the helper polls for up to 120 s for the scanning phone's
`_adb-tls-pairing._tcp` service under that name. It asks both `adb mdns services` and macOS Bonjour
(`/usr/bin/dns-sd -B`/`-L`/`-G v4`, killed after a second or two since dns-sd never exits): adb's own
mDNS client often sees nothing on a Mac with Tailscale's utun interfaces up. Then `adb pair` (success
is "Successfully paired" in the output; it can exit 0 on failure), then it waits for the device in
`adb devices -l` (by the `guid=` adb printed, or the host) and, since adb's auto-connect relies on the
same broken mDNS, runs `adb connect` to the phone's `_adb-tls-connect._tcp` service itself. mDNS means
the target phone and the Mac must share a Wi-Fi network; Tailscale alone isn't enough.

**Metro** runs per project root and belongs to the helper, not to a phone connection: a 4G drop
doesn't stop the bundler, and a phone that reconnects calls `metro.status` to get the state and the
last 500 log lines (2000 are kept). States: `stopped`, `starting` (until `GET /status` answers
`packager-status:running`), `running`, `external` (something else already serves that port — reload
works, logs don't), `exited` (crashed). Detection reads `package.json`: an `expo` dependency →
`expo start` (unless the start script is `react-native start`), else `react-native` →
`react-native start`, else it refuses. Output is split on CR/LF with ANSI stripped; the bundling
progress line is collapsed into one entry (`replace: true`); lines are classified `info` / `warn` /
`error`, and code-frame lines under an error carry `frame: true` (same level, not counted again).
Reload broadcasts `reload` on the dev server's `/message` socket like Metro's `r` key (Expo has no
`POST /reload`); falls back to `/reload`, then `r` on stdin. Stop kills the whole process group;
the helper stops every Metro when it exits. `CI` isn't set (Expo disables reloads in CI mode).

The project's own TypeScript is used when it has one; otherwise the bundled TypeScript 5.9
(`typescript@7` is the native rewrite and has no `tsserver.js`, so it can't be the fallback).

## Tests

```bash
npm test   # pairing (+ unpair/revoke and re-pair), auth refusal, LSP completions/diagnostics/definition
           # and a second relay session, format, content search (rg/git grep/grep, caps, cancellation),
           # beads list/blocked/status guard/create against a fake bd,
           # Metro detect/start/logs/reload/stop against a stand-in `react-native start`,
           # adb devices/connect/pair, QR pairing, build & run and logcat against a fake adb + gradlew,
           # emulators (fake emulator + avdslim), iOS simulators (fake xcrun + simslim + idb_companion),
           # scrcpy control messages / packet parser, idb access-unit packing,
           # MCP: uiautomator XML + selectors + tree formatting, wm size/density + window presets,
           # am start intents, rotate/dark mode/font scale, logcat/crash filtering, bounded runner,
           # WebView CDP target selection/result shaping, the mock opencode server (auth, fixtures,
           # prompt SSE), and the built dist/mcp.mjs answering initialize/tools/list/tools/call over stdio
```
