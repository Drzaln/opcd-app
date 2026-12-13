---
name: verify-on-device
description: Run OpenCode Mobile against a local or mock opencode server on an Android emulator or USB phone, drive it with the device MCP tools (snapshot/tap/wait_for/logcat, adb fallback), and check phone, 7" and 10" tablet widths in light/dark. Use after any UI or behavior change, before saying it works.
---

# Verify a change on a device

Unit tests (`./gradlew :app:testDebugUnitTest`) don't cover UI. Check UI changes in the real app.

## Ground rules

- **Ask before booting an emulator or touching a phone** unless the user asked for it in this task. Use
  what's already attached (`device_devices`); pass the serial when several are connected.
- **Test credentials only.** Use the mock server (no setup) or the local test server below (user
  `opencode`, password `secret`). Never type the user's real opencode password, and don't run prompts or
  builds in their real projects — use a throwaway folder in a temp dir.
- Don't change system settings on a real phone (VPN, airplane mode, metered). On an emulator, reset
  anything you change (`device_set_window {reset:true}`, font scale, theme).
- Security/permission dialogs on a real phone are the user's to answer.

## 0. Prefer the device MCP tools

The helper exposes a stdio MCP server (`device_*`) that reuses adb/simctl. Confirm it is up:

```bash
opencode mcp list          # → ✓ device
```

Tools: `device_devices`, `device_snapshot` (tree + PNG), `device_ui_dump`, `device_screenshot`,
`device_tap/long_press/swipe/pinch/type_text/key`, `device_wait_for`, `device_logcat`, `device_crashes`,
`device_emulator_*`/`device_sim_*`, `device_install/launch/stop_app/clear_data/grant`,
`device_set_window/rotate/dark_mode/font_scale`, `device_build_and_run`,
`device_webview_targets`/`device_webview_eval`.

Rules that keep it cheap and reliable:

- One `device_snapshot` per screen change (and after a rotate/window change) — it returns the tree and
  the image together. Use `device_ui_dump {selector}` when you only need one node.
- Address controls by tag, not coordinates: `{id: "oc.chat.input"}`, `{text: "Sessions"}`,
  `{desc: "…"}`. Tags exist only in **debug** builds (see `PROGRESS.md` → Device MCP). The editor and
  xterm pages are opaque to accessibility — tap them by point, or use `device_webview_eval`.
- Wait with `device_wait_for {selector, timeoutMs}` instead of sleeping.
- `device_tap` fails loudly on 0 or 2+ matches — follow the error, don't force coordinates.
- Reset what you change: `device_set_window {reset:true}`, `device_font_scale {value:"reset"}`,
  `device_dark_mode` back to what it was.

No MCP (server not configured, or tools absent)? Do the same flow with the adb recipes below.

## 1. Test server

Fastest, deterministic: the mock (fixtures, no real projects):

```bash
cd helper && npm run build:mock --silent && node dist/mock.mjs --port 4199 --password secret
```

It has no `/pty`, so V1 file-open in Code/terminal 404s there. For those, or for real chat/agent
behavior, run a throwaway opencode server:

```bash
mkdir -p "$TMPDIR/oc-test" && cd "$TMPDIR/oc-test" && git init -q    # throwaway project
OPENCODE_SERVER_PASSWORD=secret nohup opencode serve --port 4199 --hostname 127.0.0.1 > /tmp/opencode-serve.log 2>&1 &
```

(`make serve` does the same from the repo root, but then the server's default folder is this repo.)
Stop it with `make stop` (or `pkill -f "opencode serve --port 4199"`) when done.

Reach it from the device with a reverse port (works for emulators and USB phones; it is lost when the
emulator restarts, so re-run it if the app suddenly says offline):

```bash
adb reverse tcp:4199 tcp:4199          # add tcp:4097 too if you need the Mac helper
```

The app caches the API generation per process: restart it after swapping mock ↔ real server.

## 2. Install and add the server

```bash
./gradlew -q :app:installDebug 2>&1 | grep -E "^e:|error:"   # also catches kapt errors, not just ^e:
```

Debug deep links skip the tap chains when the app is already configured:

```bash
adb shell am start -W -a android.intent.action.VIEW -d "oc://sessions?server=<id>"
adb shell am start -W -a android.intent.action.VIEW -d "oc://chat?server=<id>&session=<id>"
adb shell am start -W -a android.intent.action.VIEW -d "oc://code?server=<id>&dir=<path>"
adb shell am start -W -a android.intent.action.VIEW -d "oc://file?server=<id>&path=<path>&line=<n>"
adb shell am start -W -a android.intent.action.VIEW -d "oc://settings"
```

Or first run: Add server → Base URL `http://127.0.0.1:4199`, username `opencode`, password `secret`.

## 3. Drive it

With MCP:

```text
device_snapshot {selector: {id: "oc.tab.code"}}      # see + confirm
device_tap {selector: {id: "oc.tab.sessions"}}
device_tap {selector: {id: "oc.sessions.new"}}
device_tap {selector: {id: "oc.chat.input"}}
device_type_text {text: "hello"}
device_tap {selector: {id: "oc.chat.send"}}
device_wait_for {selector: {id: "oc.chat.stop"}, timeoutMs: 15000}
device_logcat {tag: "AndroidRuntime", sinceMs: 30000}
```

- **Pinch/zoom** (media pager, maps): `device_pinch {center: {x: 1280, y: 800}, startDistance: 200,
  endDistance: 600}` spreads two fingers (zoom in; reverse the distances to zoom out). It injects
  through scrcpy, so it needs `scrcpy` on the Mac, and works on emulators and USB phones. Verify on a
  patterned image — a solid colour looks identical when scaled.

adb fallback:

- Screenshot: `adb exec-out screencap -p > shot.png && sips -Z 1280 shot.png >/dev/null` (macOS).
  Screenshot pixels ÷ density = dp; `adb shell input tap X Y` takes **device pixels**.
- Find things: `adb shell uiautomator dump /sdcard/u.xml && adb exec-out cat /sdcard/u.xml`
  → `resource-id="oc.…" text="…" bounds="[x1,y1][x2,y2]"` (debug builds only for tags).
- Typing: tap the field, `adb shell input text 127.0.0.1:4199`. Shortcuts:
  `adb shell input keycombination 113 30` (Ctrl+B). Back = `input keyevent 4`; hide keyboard =
  `keyevent 111` (careful: with no keyboard open, BACK navigates away).
- Drag: `adb shell input swipe x1 y1 x2 y2 700`.
- **Fresh emulators** show a Gboard "Try out your stylus" tutorial the first time you type — close it
  and re-check the field with a dump.

## 4. Sizes and themes

With MCP (sets size + density together and reports the effective dp/breakpoint):

```text
device_set_window {preset: "phone"}       # 420 dp-ish portrait
device_set_window {preset: "tablet7"}     # 960×600 dp
device_set_window {preset: "tablet10"}    # 1280×800 dp
device_set_window {reset: true}
device_rotate {orientation: "landscape"}
device_dark_mode {mode: "on"}             # then "off"
```

adb equivalents: `wm size 1920x1200 && wm density 320` (7"), `wm size 2560x1600 && wm density 320`
(10"), `wm size 1080x2400 && wm density 420` (phone), `adb emu rotate`; always
`wm size reset && wm density reset` afterwards. Theme also: Settings → Theme (put it back).

## 5. Flicker, animation and streaming

A screenshot can't show a one-frame glitch. Record and measure:

```bash
adb shell screenrecord --time-limit 4 --size 1280x800 /sdcard/r.mp4 & sleep 1.5; adb shell input tap X Y; wait
adb pull /sdcard/r.mp4 .
ffmpeg -loglevel error -i r.mp4 -vf "fps=30,scale=64:40,format=gray" -f rawvideo - | python3 -c "
import sys; d=sys.stdin.buffer.read(); n=64*40
print([round(sum(d[i:i+n])/n) for i in range(0,len(d),n)])"     # per-frame brightness; a dip = flash
ffmpeg -loglevel error -i r.mp4 -vf "fps=30,scale=320:-1,tile=6x5" -frames:v 1 sheet.png   # contact sheet
```

Repeat a few runs (a tap can land before the screen is ready); confirm the last frame shows the screen
you meant to open. For WebView internals (editor, xterm), `device_webview_eval` sees DOM state that
pixels and accessibility miss.

## 6. Report

Say what you checked and on what (device/AVD, size, theme, mock vs real server version), and what you
didn't. Update `PROGRESS.md` for anything non-obvious you learned.
