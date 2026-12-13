// MCP server tests: pure selector/command helpers against fixtures (no device needed), the bounded
// runner, and the built stdio server answering initialize/tools/list/tools/call with a fake adb.
import { test } from "node:test"
import assert from "node:assert/strict"
import { spawn } from "node:child_process"
import { chmodSync, mkdtempSync, writeFileSync } from "node:fs"
import { tmpdir } from "node:os"
import { join } from "node:path"
import { fileURLToPath } from "node:url"
import {
  decodeXml, dedupeMatches, describeNode, dumpTree, extractUiXml, filterTree, findMatches, formatTree,
  parseBounds, parseSelector, parseUiDump, chooseNode, centerOf, shortClass, shortId,
} from "../dist/test/mcp/selector.js"
import {
  amStartPlan, checkAppId, crashesFrom, darkModeArgs, effectiveWindow, escapeInputText, filterLogcat,
  fontScaleArgs, fontScaleValue, keyCommand, layoutFor, logcatArgs, parseAmStart, parseComponent, parseFocus,
  parseLogLevel, parseNightMode, parseSize, parseWmDensity, parseWmSize, resolveActivityArgs, rotateCommands,
  rotationLabel, routeUri, swipeArgs, swipePoints, typeTextCommand, windowArgs, windowPlan, WINDOW_RESET_ARGS,
} from "../dist/test/mcp/commands.js"
import { pngSize, runBounded } from "../dist/test/mcp/deviceExec.js"
import {
  PINCH_DEFAULTS, TOUCH_DOWN, TOUCH_MOVE, TOUCH_UP, parseDisplaySize, pinchPlan, scrcpyTouchMessage,
} from "../dist/test/mcp/gestures.js"
import {
  noWebViewError, pageTargets, parseForwardPort, parsePid, parseTargets, pickTarget, shapeEvalResult, targetLines,
} from "../dist/test/mcp/cdp.js"

const node = (attrs) => `<node ${Object.entries(attrs).map(([k, v]) => `${k}="${v}"`).join(" ")} />`
const base = (bounds, extra = {}) => ({ index: "0", text: "", "resource-id": "", class: "android.widget.TextView", package: "com.opencode.mobile", "content-desc": "", checkable: "false", checked: "false", clickable: "false", enabled: "true", focusable: "false", focused: "false", scrollable: "false", "long-clickable": "false", password: "false", selected: "false", ...extra, bounds })

const XML = `<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0">
  <node index="0" text="" resource-id="" class="android.widget.FrameLayout" package="com.opencode.mobile" content-desc="" checkable="false" checked="false" clickable="false" enabled="true" focusable="false" focused="false" scrollable="false" long-clickable="false" password="false" selected="false" bounds="[0,0][1080,2400]">
    ${node(base("[48,120][420,180]", { text: "Sessions", "resource-id": "com.opencode.mobile:id/oc.title" }))}
    ${node(base("[48,220][900,280]", { text: "OpenCode &amp; friends &gt; all" }))}
    ${node(base("[940,90][1030,180]", { class: "android.widget.ImageButton", "resource-id": "com.opencode.mobile:id/oc.search", "content-desc": "Search sessions", clickable: "true", "long-clickable": "true", focusable: "true" }))}
    <node index="3" text="Send" resource-id="com.opencode.mobile:id/oc.composer.send" class="android.widget.Button" package="com.opencode.mobile" content-desc="" checkable="false" checked="false" clickable="true" enabled="true" focusable="true" focused="false" scrollable="false" long-clickable="false" password="false" selected="false" bounds="[900,2200][1040,2340]">
      ${node(base("[900,2200][1040,2340]", { text: "Send" }))}
    </node>
    ${node(base("[48,400][400,460]", { text: "Item" }))}
    ${node(base("[48,500][400,560]", { text: "Item" }))}
    ${node(base("[48,600][400,660]", { text: "a > b" }))}
    ${node(base("[48,700][300,760]", { class: "android.widget.Button", text: "Off", enabled: "false" }))}
  </node>
</hierarchy>`

const root = parseUiDump(XML)

// ── Dump parsing ────────────────────────────────────────────────────────────────────────────────

test("parseUiDump reads attributes, entities, self-closing nodes and bounds", () => {
  assert.equal(root.cls, "android.widget.FrameLayout")
  assert.equal(root.children.length, 8)
  assert.equal(root.children[1].text, "OpenCode & friends > all")
  assert.equal(root.children[2].desc, "Search sessions")
  assert.equal(root.children[2].longClickable, true)
  assert.equal(root.children[3].children.length, 1)
  assert.deepEqual(root.children[3].bounds, { x1: 900, y1: 2200, x2: 1040, y2: 2340 })
  assert.equal(root.children[7].enabled, false)
  assert.equal(root.children[7].checked, null)
})

test("parseBounds + entity decoding + class/id shortening", () => {
  assert.deepEqual(parseBounds("[0,0][1080,2400]"), { x1: 0, y1: 0, x2: 1080, y2: 2400 })
  assert.deepEqual(parseBounds("nonsense"), { x1: 0, y1: 0, x2: 0, y2: 0 })
  assert.equal(decodeXml("a &lt; b &amp; c &#65; &#x42;"), "a < b & c A B")
  assert.equal(shortClass("android.widget.Button"), "Button")
  assert.equal(shortClass("android.view.View"), "View")
  assert.equal(shortId("com.opencode.mobile:id/oc.composer.send"), "oc.composer.send")
})

test("extractUiXml ignores uiautomator's notices", () => {
  const xml = extractUiXml("UI hierchary dumped to: /dev/tty\n" + XML + "\nSome trailing text")
  assert.ok(xml.startsWith("<hierarchy"))
  assert.ok(xml.endsWith("</hierarchy>"))
  assert.equal(extractUiXml("no xml here"), null)
})

// ── Selectors ───────────────────────────────────────────────────────────────────────────────────

test("parseSelector accepts strings, ids, descs and points", () => {
  assert.equal(parseSelector("Send"), "Send")
  assert.deepEqual(parseSelector({ text: " Send ", id: "oc.composer.send" }), { text: "Send", id: "oc.composer.send" })
  assert.deepEqual(parseSelector({ point: { x: 980.4, y: 120.2 } }), { point: { x: 980, y: 120 } })
  assert.throws(() => parseSelector(""), /Selector can't be empty/)
  assert.throws(() => parseSelector({}), /Selector needs/)
  assert.throws(() => parseSelector({ point: { x: "a", y: 1 } }), /numeric/)
})

test("text/desc matching is a case-insensitive substring; id is a suffix", () => {
  assert.equal(findMatches(root, "sessions").length, 1)
  assert.equal(findMatches(root, "SESS").length, 1)
  assert.equal(findMatches(root, { id: "oc.composer.send" }).length, 1)
  assert.equal(findMatches(root, { id: "com.opencode.mobile:id/oc.search" }).length, 1)
  assert.equal(findMatches(root, { desc: "search" }).length, 1)
  assert.equal(findMatches(root, { text: "Send", id: "oc.composer.send" }).length, 1)
  assert.equal(findMatches(root, { text: "Send", id: "oc.search" }).length, 0)
  assert.equal(findMatches(root, { text: "missing" }).length, 0)
})

test("a point selector picks the deepest node under it", () => {
  const matches = findMatches(root, { point: { x: 980, y: 120 } })
  assert.equal(matches.length, 1)
  assert.equal(shortId(matches[0].node.id), "oc.search")
  assert.equal(centerOf(matches[0].node).x, 985)
  assert.equal(findMatches(root, { point: { x: 5, y: 5 } }).length, 1)
})

test("dedupe keeps one node per element and prefers the clickable one", () => {
  const matches = dedupeMatches(findMatches(root, { text: "Send" }))
  assert.equal(matches.length, 1)
  assert.equal(matches[0].node.clickable, true)
  assert.equal(shortId(matches[0].node.id), "oc.composer.send")
})

test("chooseNode resolves one node, errors with candidates for 0 and 2+", () => {
  assert.equal(chooseNode(root, "Sessions").text, "Sessions")
  assert.equal(chooseNode(root, { id: "oc.composer.send" }).clickable, true)
  assert.throws(() => chooseNode(root, "Item"), /2 nodes match text "Item".*refine/s)
  assert.throws(() => chooseNode(root, "missing"), /No visible node matches text "missing"/)
})

// ── Tree formatting ────────────────────────────────────────────────────────────────────────────

test("describeNode prints dp bounds, text, desc, id and flags", () => {
  const line = describeNode(root.children[2], { density: 480 })
  assert.match(line, /^ImageButton desc:"Search sessions" #oc\.search \[313,30 30×30\] click long$/)
  const off = describeNode(root.children[7], { density: 480 })
  assert.match(off, /^Button "Off" \[16,233 84×20\] disabled$/)
})

test("formatTree is indented, capped and reports the hidden count", () => {
  const all = formatTree(root, { density: 480 })
  assert.equal(all.nodes, 10)
  assert.equal(all.hidden, 0)
  assert.match(all.text.split("\n")[1], /^  TextView "Sessions" #oc\.title/)
  const capped = formatTree(root, { maxNodes: 3 })
  const lines = capped.text.split("\n")
  assert.equal(lines.length, 4)
  assert.match(lines[3], /^… 7 more nodes/)
  assert.equal(capped.hidden, 7)
})

test("text is clipped to maxText", () => {
  assert.match(describeNode(root.children[1], { maxText: 10 }), /"OpenCode …"/)
})

test("filterTree keeps matches plus ancestors", () => {
  const filtered = filterTree(root, { text: "Item" })
  assert.equal(filtered.matched, 2)
  assert.equal(filtered.root.children.length, 2)
  assert.deepEqual(filterTree(root, "nothing"), { root: null, matched: 0 })
  const dump = dumpTree(root, { selector: { id: "oc.search" }, density: 480 })
  assert.match(dump.text, /ImageButton desc:"Search sessions"/)
  assert.match(dumpTree(root, { selector: "nope" }).text, /No node matches text "nope"/)
})

// ── Window + density ───────────────────────────────────────────────────────────────────────────

test("wm size/density parsing and effective dp", () => {
  assert.deepEqual(parseSize("1080x2400"), { width: 1080, height: 2400 })
  assert.equal(parseSize("nope"), null)
  const size = parseWmSize("Physical size: 1600x2560\nOverride size: 1280x800")
  assert.deepEqual(size, { physical: { width: 1600, height: 2560 }, override: { width: 1280, height: 800 } })
  const density = parseWmDensity("Physical density: 320\nOverride density: 160")
  assert.equal(density.override, 160)
  const effective = effectiveWindow(size, density)
  assert.equal(effective.widthDp, 1280)
  assert.equal(effective.heightDp, 800)
  assert.equal(effective.layout, "wide-3pane")
  const native = effectiveWindow({ physical: { width: 1600, height: 2560 }, override: null }, { physical: 320, override: null })
  assert.equal(native.widthDp, 800)
  assert.equal(native.layout, "wide")
  assert.equal(effectiveWindow({ physical: null, override: null }, { physical: null, override: null }), null)
})

test("window presets are exact dp and reversible", () => {
  const ten = windowPlan({ preset: "tablet10" })
  assert.deepEqual({ w: ten.widthPx, h: ten.heightPx, d: ten.density, layout: ten.layout }, { w: 1280, h: 800, d: 160, layout: "wide-3pane" })
  assert.deepEqual(windowArgs(ten), { size: ["wm", "size", "1280x800"], density: ["wm", "density", "160"] })
  assert.equal(windowPlan({ preset: "tablet7" }).widthDp, 960)
  assert.equal(windowPlan({ preset: "phone" }).layout, "phone")
  const explicit = windowPlan({ widthDp: 411, heightDp: 891, density: 480 })
  assert.deepEqual([explicit.widthPx, explicit.heightPx, explicit.widthDp, explicit.layout], [1233, 2673, 411, "phone"])
  assert.deepEqual(WINDOW_RESET_ARGS.size, ["wm", "size", "reset"])
  assert.throws(() => windowPlan({ preset: "watch" }), /Unknown preset/)
  assert.throws(() => windowPlan({ widthDp: 100, heightDp: 100 }), /200–3000/)
  assert.throws(() => windowPlan({ widthDp: 400, heightDp: 400, density: 999 }), /72–640/)
  assert.equal(layoutFor(719), "phone")
  assert.equal(layoutFor(720), "wide")
  assert.equal(layoutFor(1000), "wide-3pane")
})

// ── Intents ───────────────────────────────────────────────────────────────────────────────────

test("am start: component, MAIN/LAUNCHER, route and extras", () => {
  assert.deepEqual(amStartPlan({ appId: "com.opencode.mobile", component: "com.opencode.mobile/.MainActivity" }).args,
    ["am", "start", "-W", "-n", "com.opencode.mobile/.MainActivity"])
  assert.deepEqual(amStartPlan({ appId: "com.opencode.mobile" }).args,
    ["am", "start", "-W", "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", "-p", "com.opencode.mobile"])
  const routed = amStartPlan({ appId: "com.opencode.mobile", route: "chat/42", extras: { session: "abc", flag: true, n: 3 } })
  assert.deepEqual(routed.args, ["am", "start", "-W", "-a", "android.intent.action.VIEW", "-d", "oc://chat/42", "-p", "com.opencode.mobile", "--es", "session", "abc", "--ez", "flag", "true", "--ei", "n", "3"])
  assert.equal(routed.route, "oc://chat/42")
  assert.equal(amStartPlan({ appId: "com.opencode.mobile", component: "com.opencode.mobile/MainActivity" }).component, "com.opencode.mobile/.MainActivity")
  assert.equal(amStartPlan({ appId: "com.opencode.mobile", component: "com.opencode.mobile/.MainActivity" }).component, "com.opencode.mobile/.MainActivity")
  assert.throws(() => checkAppId("not-a-package"), /package name/)
  assert.throws(() => amStartPlan({ appId: "com.opencode.mobile", extras: { "bad key": "x" } }), /invalid name/)
})

test("routeUri accepts paths and absolute URIs, rejects junk", () => {
  assert.equal(routeUri("chat/42"), "oc://chat/42")
  assert.equal(routeUri("/chat/42"), "oc://chat/42")
  assert.equal(routeUri("myapp://x"), "myapp://x")
  assert.throws(() => routeUri("has space"), /short path or an absolute URL/)
  assert.throws(() => routeUri(""), /can't be empty/)
})

test("resolve-activity and am start output parsing", () => {
  assert.deepEqual(resolveActivityArgs("com.opencode.mobile"), ["cmd", "package", "resolve-activity", "--brief", "com.opencode.mobile"])
  assert.equal(parseComponent("priority=0 preferredOrder=0 match=0x108000\ncom.opencode.mobile/.MainActivity\n"), "com.opencode.mobile/.MainActivity")
  assert.equal(parseComponent("No activity found"), null)
  const ok = parseAmStart(`Starting: Intent { cmp=com.opencode.mobile/.MainActivity }
Status: ok
LaunchState: COLD
Activity: com.opencode.mobile/.MainActivity
ThisTime: 512
TotalTime: 540`)
  assert.equal(ok.ok, true)
  assert.equal(ok.launchState, "COLD")
  assert.equal(ok.totalTimeMs, 540)
  assert.equal(ok.component, "com.opencode.mobile/.MainActivity")
  const slow = parseAmStart("Status: ok\nLaunchTime: 480\nTotalTime: 500\nWarning: Activity not started, intent delivered")
  assert.equal(slow.launchTimeMs, 480)
  assert.match(slow.warning, /intent delivered/)
  const bad = parseAmStart("Error: Activity not started, unable to resolve Intent { act=android.intent.action.VIEW }")
  assert.equal(bad.ok, false)
  assert.match(bad.error, /unable to resolve/)
})

test("parseFocus finds the focused window or app", () => {
  assert.equal(parseFocus("  mCurrentFocus=Window{1a2b u0 com.opencode.mobile/com.opencode.mobile.MainActivity}"), "com.opencode.mobile/com.opencode.mobile.MainActivity")
  assert.equal(parseFocus("  mFocusedApp=ActivityRecord{1a2b u0 com.opencode.mobile/.MainActivity t42}"), "com.opencode.mobile/.MainActivity")
  assert.equal(parseFocus("nothing"), null)
})

// ── Rotation, dark mode, font scale ───────────────────────────────────────────────────────────

test("rotate disables auto-rotate and sets user_rotation", () => {
  assert.deepEqual(rotateCommands("landscape"), [
    ["settings", "put", "system", "accelerometer_rotation", "0"],
    ["settings", "put", "system", "user_rotation", "1"],
  ])
  assert.deepEqual(rotateCommands("portrait")[1], ["settings", "put", "system", "user_rotation", "0"])
  assert.deepEqual(rotateCommands("auto"), [["settings", "put", "system", "accelerometer_rotation", "1"]])
  assert.throws(() => rotateCommands("sideways"), /portrait, landscape or auto/)
  assert.equal(rotationLabel("1"), "landscape (90°)")
})

test("dark mode and font scale commands", () => {
  assert.deepEqual(darkModeArgs("on"), ["cmd", "uimode", "night", "yes"])
  assert.equal(parseNightMode("Night mode: yes"), true)
  assert.equal(parseNightMode("Night mode: no"), false)
  assert.equal(fontScaleValue("1.5"), 1.5)
  assert.equal(fontScaleValue("reset"), "reset")
  assert.equal(fontScaleValue(undefined), "reset")
  assert.throws(() => fontScaleValue(2.5), /0.85–2.0/)
  assert.deepEqual(fontScaleArgs(1.2), ["settings", "put", "system", "font_scale", "1.2"])
  assert.deepEqual(fontScaleArgs("reset"), ["settings", "delete", "system", "font_scale"])
})

// ── Input ─────────────────────────────────────────────────────────────────────────────────────

test("named keys, ctrl combos and function keys", () => {
  assert.deepEqual(keyCommand("back").args, ["input", "keyevent", "4"])
  assert.deepEqual(keyCommand("ENTER").args, ["input", "keyevent", "66"])
  assert.deepEqual(keyCommand("ctrl+a").args, ["input", "keycombination", "113", "29"])
  assert.deepEqual(keyCommand("ctrl+2").args, ["input", "keycombination", "113", "9"])
  assert.deepEqual(keyCommand("f12").args, ["input", "keyevent", "142"])
  assert.throws(() => keyCommand("f13"), /F1–F12 only/)
  assert.throws(() => keyCommand("ctrl+!"), /letter/)
  assert.throws(() => keyCommand("bogus"), /Unknown key/)
})

test("input text escapes spaces and shell characters, rejects line breaks", () => {
  assert.equal(escapeInputText("hi there"), "hi%sthere")
  assert.equal(escapeInputText("a&b"), "a\\&b")
  assert.equal(escapeInputText("it's"), "it\\'s")
  assert.deepEqual(typeTextCommand("a b"), ["input", "text", "a%sb"])
  assert.throws(() => escapeInputText("two\nlines"), /line breaks/)
  assert.throws(() => escapeInputText(""), /can't be empty/)
  assert.throws(() => escapeInputText("x".repeat(2001)), /2000 characters/)
})

test("swipe geometry for directions and points", () => {
  const screen = { width: 1000, height: 2000 }
  assert.deepEqual(swipePoints(screen, {}), { from: { x: 500, y: 1500 }, to: { x: 500, y: 500 } })
  assert.deepEqual(swipePoints(screen, { direction: "up" }), { from: { x: 500, y: 1500 }, to: { x: 500, y: 500 } })
  assert.deepEqual(swipePoints(screen, { direction: "down" }), { from: { x: 500, y: 500 }, to: { x: 500, y: 1500 } })
  assert.deepEqual(swipePoints(screen, { direction: "left" }), { from: { x: 750, y: 1000 }, to: { x: 250, y: 1000 } })
  assert.deepEqual(swipePoints(screen, { from: { x: -5, y: 5000 }, to: { x: 2000, y: -3 } }), { from: { x: 0, y: 1999 }, to: { x: 999, y: 0 } })
  assert.deepEqual(swipeArgs({ x: 1, y: 2 }, { x: 3, y: 4 }), ["input", "swipe", "1", "2", "3", "4", "300"])
  assert.equal(swipeArgs({ x: 1, y: 2 }, { x: 3, y: 4 }, 99999)[6], "5000")
})

// ── Pinch ─────────────────────────────────────────────────────────────────────────────────────

test("pinch defaults: screen centre, 200→600 px horizontal, 300 ms", () => {
  const screen = { width: 1280, height: 800 }
  const plan = pinchPlan(screen)
  assert.deepEqual(plan.center, { x: 640, y: 400 })
  assert.deepEqual([plan.startDistance, plan.endDistance, plan.angle, plan.durationMs], [200, 600, 0, 300])
  assert.deepEqual(plan.start, [{ x: 540, y: 400 }, { x: 740, y: 400 }])
  assert.deepEqual(plan.end, [{ x: 340, y: 400 }, { x: 940, y: 400 }])
  assert.equal(plan.frames.length, 11) // down + 9 moves + up (10 steps)
  assert.deepEqual(plan.frames[0].touches.map((t) => [t.pointer, t.action, t.x, t.y]), [[1, 0, 540, 400], [2, 0, 740, 400]])
  assert.deepEqual(plan.frames.at(-1).touches.map((t) => [t.pointer, t.action]), [[1, 1], [2, 1]])
  assert.deepEqual(plan.frames.map((f) => f.atMs), [0, 30, 60, 90, 120, 150, 180, 210, 240, 270, 300])
  assert.deepEqual(plan.frames[5].touches.map((t) => [t.x, t.y]), [[440, 400], [840, 400]])
  assert.equal(plan.clampedFrames, 0)
  assert.deepEqual({ ...PINCH_DEFAULTS }, { startDistance: 200, endDistance: 600, angle: 0, durationMs: 300 })
})

test("pinch angle, zoom direction and duration are respected", () => {
  const screen = { width: 1000, height: 2000 }
  const vertical = pinchPlan(screen, { angle: 90 })
  assert.deepEqual(vertical.start, [{ x: 500, y: 900 }, { x: 500, y: 1100 }])
  assert.deepEqual(vertical.end, [{ x: 500, y: 700 }, { x: 500, y: 1300 }])
  assert.deepEqual(pinchPlan(screen, { angle: 450 }).start, vertical.start) // 450° ≡ 90°
  assert.deepEqual(pinchPlan(screen, { angle: -90 }).end, [{ x: 500, y: 1300 }, { x: 500, y: 700 }])
  const diagonal = pinchPlan(screen, { angle: 45 })
  assert.deepEqual(diagonal.start, [{ x: 429, y: 929 }, { x: 571, y: 1071 }])
  const zoomOut = pinchPlan(screen, { startDistance: 600, endDistance: 200 })
  assert.deepEqual(zoomOut.start, [{ x: 200, y: 1000 }, { x: 800, y: 1000 }])
  assert.deepEqual(zoomOut.end, [{ x: 400, y: 1000 }, { x: 600, y: 1000 }])
  const fast = pinchPlan(screen, { durationMs: 100 })
  assert.equal(fast.durationMs, 100)
  assert.equal(fast.frames.at(-1).atMs, 100)
  assert.equal(fast.steps, 4) // at least 4 move intervals
  const slow = pinchPlan(screen, { durationMs: 60_000 })
  assert.equal(slow.durationMs, 5000)
  assert.equal(slow.steps, 24)
  assert.equal(pinchPlan(screen, { durationMs: 1 }).durationMs, 50)
})

test("pinch bounds-check the centre and start points, clamps the end", () => {
  const screen = { width: 1280, height: 800 }
  assert.throws(() => pinchPlan(screen, { center: { x: 1280, y: 400 } }), /center \(1280,400\) is outside the 1280×800 screen/)
  assert.throws(() => pinchPlan(screen, { center: { x: -1, y: 100 } }), /outside the 1280×800 screen/)
  assert.throws(() => pinchPlan(screen, { center: { x: "a", y: 1 } }), /center\.x must be a number/)
  assert.throws(() => pinchPlan(screen, { center: { x: 10 } }), /center needs numeric x and y/)
  assert.throws(() => pinchPlan({ width: 0, height: 0 }), /screen size is unknown/)
  assert.throws(() => pinchPlan(screen, { center: { x: 10, y: 400 } }), /start points .* outside .* move center or lower startDistance/)
  assert.throws(() => pinchPlan(screen, { startDistance: 0 }), /startDistance must be between 1 and 4000 px/)
  assert.throws(() => pinchPlan(screen, { endDistance: 4001 }), /endDistance must be between 1 and 4000 px/)
  assert.throws(() => pinchPlan(screen, { angle: "nope" }), /angle must be a number/)
  const edge = pinchPlan({ width: 300, height: 300 }, { center: { x: 150, y: 150 }, startDistance: 100, endDistance: 600 })
  assert.deepEqual(edge.end, [{ x: 0, y: 150 }, { x: 299, y: 150 }])
  assert.ok(edge.clampedFrames > 0)
  assert.equal(edge.frames.at(-1).touches[0].x, 0)
})

test("scrcpy touch messages carry both pointer ids and no mouse buttons", () => {
  const size = { width: 1280, height: 800 }
  const down = scrcpyTouchMessage(TOUCH_DOWN, 1, { x: 10, y: 20 }, size)
  assert.equal(down.length, 32)
  assert.deepEqual([down[0], down[1]], [2, 0]) // INJECT_TOUCH_EVENT, ACTION_DOWN
  assert.equal(down.readBigUInt64BE(2), 1n)
  assert.deepEqual([down.readInt32BE(10), down.readInt32BE(14)], [10, 20])
  assert.deepEqual([down.readUInt16BE(18), down.readUInt16BE(20)], [1280, 800])
  assert.equal(down.readUInt16BE(22), 0xffff)
  assert.deepEqual([down.readUInt32BE(24), down.readUInt32BE(28)], [0, 0])
  const up = scrcpyTouchMessage(TOUCH_UP, 2, { x: 1, y: 2 }, size)
  assert.deepEqual([up[1], up.readBigUInt64BE(2), up.readUInt16BE(22)], [TOUCH_UP, 2n, 0])
  assert.equal(scrcpyTouchMessage(TOUCH_MOVE, 2, { x: 1.4, y: 2.6 }, size).readInt32BE(10), 1)
  assert.equal(scrcpyTouchMessage(TOUCH_MOVE, 2, { x: 1.4, y: 2.6 }, size).readInt32BE(14), 3)
  assert.throws(() => scrcpyTouchMessage(3, 1, { x: 0, y: 0 }, size), /down \(0\), up \(1\) or move \(2\)/)
  assert.throws(() => scrcpyTouchMessage(TOUCH_DOWN, -1, { x: 0, y: 0 }, size), /non-negative integer/)
  assert.throws(() => scrcpyTouchMessage(TOUCH_DOWN, 1, { x: 0, y: 0 }, { width: 0, height: 0 }), /1–65535/)
})

test("parseDisplaySize reads the rotated display size", () => {
  assert.deepEqual(parseDisplaySize("  init=2560x1600 320dpi cur=2560x1600 app=2560x1600 rng=1600x1600-2560x2560"), { width: 2560, height: 1600 })
  assert.deepEqual(parseDisplaySize("Display: mDisplayId=0\n  init=1080x2400 cur=2400x1080 app=2400x1080"), { width: 2400, height: 1080 })
  assert.equal(parseDisplaySize("Physical size: 1080x2400"), null)
})

// ── Logcat ────────────────────────────────────────────────────────────────────────────────────

const LOGS = [
  "11-18 17:01:02.000  1234  1250 I ReactNativeJS: hello",
  "11-18 17:01:03.000  1234  1250 D ReactNativeJS: debug noise",
  "11-18 17:01:04.000  1234  1250 W ReactNativeJS: Possible unhandled promise",
  "11-18 17:01:05.000  1234  1250 E AndroidRuntime: FATAL EXCEPTION: main",
  "11-18 17:01:06.000  1234  1250 V Choreographer: frame",
  "I/Other( 99): brief hi",
]

test("logcat args stay a bounded tail", () => {
  assert.deepEqual(logcatArgs({ maxLines: 10 }), ["logcat", "-d", "-v", "threadtime", "-t", "400"])
  assert.deepEqual(logcatArgs({ maxLines: 200 }), ["logcat", "-d", "-v", "threadtime", "-t", "6000"])
  assert.equal(parseLogLevel("warning"), "W")
  assert.equal(parseLogLevel("verbose"), "V")
  assert.throws(() => parseLogLevel("chatty"), /level must be/)
})

test("filterLogcat applies tag, minimum level and caps", () => {
  const info = filterLogcat(LOGS, { level: "I", sinceMs: 90_000, maxLines: 10 })
  assert.equal(info.lines.length, 4)
  assert.ok(info.lines.every((l) => !/debug noise|frame/.test(l)))
  assert.equal(info.dropped, 2)
  const tagged = filterLogcat(LOGS, { tag: "reactnativejs", level: "V", sinceMs: 90_000 })
  assert.equal(tagged.lines.length, 3)
  const errors = filterLogcat(LOGS, { level: "error", sinceMs: 90_000 })
  assert.equal(errors.lines.length, 1)
  assert.match(errors.lines[0], /FATAL EXCEPTION/)
  assert.equal(filterLogcat(LOGS, { sinceMs: 90_000, maxLines: 2 }).lines.length, 2)
})

test("filterLogcat honours sinceMs relative to the newest line", () => {
  const lines = [
    "11-18 17:00:00.000  1234  1250 I Old: too old",
    "11-18 17:01:59.000  1234  1250 I Fresh: just now",
  ]
  assert.deepEqual(filterLogcat(lines, { sinceMs: 20_000 }).lines, [lines[1]])
  assert.equal(filterLogcat(lines, { sinceMs: 0 }).lines.length, 2)
})

test("crashesFrom keeps FATAL/ANR blocks and process deaths, capped", () => {
  const lines = [
    "11-18 17:01:04.100  1234  1250 E AndroidRuntime: FATAL EXCEPTION: main",
    "11-18 17:01:04.100  1234  1250 E AndroidRuntime: Process: com.opencode.mobile, PID: 1234",
    "11-18 17:01:04.100  1234  1250 E AndroidRuntime: java.lang.IllegalStateException: boom",
    "11-18 17:01:04.100  1234  1250 E AndroidRuntime: \tat com.opencode.mobile.Main.onCreate(Main.kt:12)",
    "11-18 17:01:04.200  1234  1250 I ActivityManager: Start proc 5555:com.other/u0a1 for activity",
    "11-18 17:01:06.000  1234  1250 E ActivityManager: ANR in com.opencode.mobile (com.opencode.mobile/.MainActivity)",
    "11-18 17:01:06.000  1234  1250 E ActivityManager: Reason: Input dispatching timed out",
    "11-18 17:01:07.000  1234  1250 I ActivityManager: Process com.opencode.mobile (pid 1234) has died",
  ]
  const crashes = crashesFrom(lines)
  assert.equal(crashes.count, 3)
  assert.match(crashes.lines.join("\n"), /FATAL EXCEPTION: main/)
  assert.match(crashes.lines.join("\n"), /IllegalStateException/)
  assert.match(crashes.lines.join("\n"), /ANR in/)
  assert.doesNotMatch(crashes.lines.join("\n"), /Start proc 5555/)
  assert.equal(crashesFrom(lines, { maxLines: 2 }).lines.length, 2)
  assert.equal(crashesFrom(["11-18 17:01:00.000  1  1 I Clean: nothing bad"]).count, 0)
})

// ── Bounded runner ────────────────────────────────────────────────────────────────────────────

test("runBounded kills a stuck command and names the tool, serial and command", async () => {
  const started = Date.now()
  await assert.rejects(
    runBounded(process.execPath, ["-e", "setTimeout(() => {}, 5000)"], { tool: "tap", serial: "emulator-1", timeoutMs: 150 }),
    (e) => {
      assert.match(e.message, /^tap emulator-1: `/)
      assert.match(e.message, /timed out after 150 ms/)
      assert.match(e.message, /setTimeout/)
      return true
    },
  )
  assert.ok(Date.now() - started < 3000, "the command should be killed, not awaited")
})

test("runBounded truncates output at maxBytes", async () => {
  const result = await runBounded(process.execPath, ["-e", "process.stdout.write('x'.repeat(5000))"], { tool: "logcat", maxBytes: 200 })
  assert.equal(result.truncated, true)
  assert.ok(result.stdout.length <= 200)
})

test("runBounded surfaces stderr on a failed command", async () => {
  await assert.rejects(
    runBounded(process.execPath, ["-e", "process.stderr.write('boom');process.exit(1)"], { tool: "snapshot", serial: "emulator-2" }),
    /snapshot emulator-2: `.*` failed \(exit 1\): boom/,
  )
})

test("pngSize reads the IHDR dimensions and rejects other data", () => {
  const png = Buffer.alloc(24)
  png[0] = 0x89
  png.write("PNG", 1, "ascii")
  png.writeUInt32BE(720, 16)
  png.writeUInt32BE(1600, 20)
  assert.deepEqual(pngSize(png), { width: 720, height: 1600 })
  assert.equal(pngSize(Buffer.from("<html>")), null)
})

// ── WebView CDP target selection ──────────────────────────────────────────────────────────────

const CDP_TARGETS = [
  { id: "page-editor", type: "page", title: "OpenCode editor", url: "file:///android_asset/editor/editor.html", wsUrl: "ws://127.0.0.1:9000/devtools/page/1" },
  { id: "page-term", type: "page", title: "OpenCode terminal", url: "file:///android_asset/terminal/terminal.html", wsUrl: "ws://127.0.0.1:9000/devtools/page/2" },
  { id: "worker", type: "service_worker", title: "sw", url: "https://example.test/sw.js", wsUrl: "ws://127.0.0.1:9000/devtools/page/3" },
  { id: "no-ws", type: "page", title: "No socket", url: "file:///nows.html", wsUrl: null },
]

test("parseTargets accepts /json rows and drops malformed ones", () => {
  const targets = parseTargets(CDP_TARGETS.concat([null, 42, {}, { id: "x", type: "page" }]))
  assert.equal(targets.length, 4)
  assert.equal(targets[0].title, "OpenCode editor")
  assert.equal(targets[3].wsUrl, null)
  assert.deepEqual(parseTargets({ targets: CDP_TARGETS }), [])
  assert.deepEqual(parseTargets("nope"), [])
})

test("pickTarget needs one page and a disambiguating url substring", () => {
  const pages = pageTargets(CDP_TARGETS)
  assert.deepEqual(pages.map((t) => t.id), ["page-editor", "page-term"])
  assert.throws(() => pickTarget(CDP_TARGETS), /2 WebView targets.*pass url/s)
  assert.equal(pickTarget(CDP_TARGETS, "terminal").id, "page-term")
  assert.equal(pickTarget(CDP_TARGETS, "EDITOR").id, "page-editor")
  assert.throws(() => pickTarget(CDP_TARGETS, "missing"), /no WebView target matches "missing"/)
  const twins = [CDP_TARGETS[0], { ...CDP_TARGETS[1], url: "file:///android_asset/editor/other.html" }]
  assert.throws(() => pickTarget(twins, "editor"), /2 WebView targets match.*longer url/s)
  assert.throws(() => pickTarget([]), /enable a debug build/)
  assert.match(noWebViewError("dev.opencode.mobile").message, /no debuggable WebView in dev\.opencode\.mobile.*enable a debug build/s)
  assert.match(targetLines(CDP_TARGETS), /- OpenCode editor \[page\] file:\/\/\/android_asset\/editor\/editor\.html/)
})

test("about:blank targets are picked by their enriched label", () => {
  const blank = [
    { id: "page-editor", type: "page", title: "about:blank", url: "about:blank", wsUrl: "ws://127.0.0.1:1/a", label: "CodeMirror editor" },
    { id: "page-term", type: "page", title: "about:blank", url: "about:blank", wsUrl: "ws://127.0.0.1:1/b", label: "xterm terminal" },
  ]
  assert.equal(pickTarget(blank, "editor").id, "page-editor")
  assert.equal(pickTarget(blank, "xterm").id, "page-term")
  assert.throws(() => pickTarget(blank, "blank"), /2 WebView targets match/)
  assert.match(targetLines(blank), /- CodeMirror editor \[page\] about:blank/)
})

test("parsePid and parseForwardPort reject unusable adb output", () => {
  assert.equal(parsePid("4321\n"), 4321)
  assert.throws(() => parsePid(""), /no app pid.*pass pid/s)
  assert.throws(() => parsePid("12 34"), /several pids match.*pass pid/s)
  assert.equal(parseForwardPort("45678\n"), 45678)
  assert.throws(() => parseForwardPort("error: no devices"), /didn't report a port/)
})

test("shapeEvalResult returns values and structured exceptions", () => {
  assert.deepEqual(shapeEvalResult({ result: { type: "string", value: "Mock session" } }), { text: "Mock session", isException: false })
  assert.equal(shapeEvalResult({ result: { type: "object", value: { a: 1 } } }).text, "{\"a\":1}")
  assert.equal(shapeEvalResult({ result: { type: "boolean", value: false } }).text, "false")
  assert.equal(shapeEvalResult({ result: { type: "undefined" } }).text, "undefined")
  assert.equal(shapeEvalResult({ result: { type: "number", unserializableValue: "NaN" } }).text, "NaN")
  assert.equal(shapeEvalResult({ result: { type: "object", description: "Promise {}" } }).text, "Promise {}")
  const thrown = shapeEvalResult({ exceptionDetails: { text: "Uncaught", lineNumber: 0, columnNumber: 4, exception: { description: "Error: boom\n    at <anonymous>:1:5" } } })
  assert.equal(thrown.isException, true)
  assert.match(thrown.text, /^Exception \(line 1, column 5\): Error: boom/)
  const long = shapeEvalResult({ result: { type: "string", value: "x".repeat(9000) } })
  assert.equal(long.text.length, 8193)
  assert.ok(long.text.endsWith("…"))
})

// ── stdio server ──────────────────────────────────────────────────────────────────────────────

const MCP = fileURLToPath(new URL("../dist/mcp.mjs", import.meta.url))
const EXPECTED_TOOLS = [
  "devices", "snapshot", "ui_dump", "screenshot", "tap", "long_press", "swipe", "pinch", "type_text", "key", "wait_for", "logcat", "crashes",
  "emulator_list", "emulator_start", "emulator_stop", "sim_list", "sim_start", "sim_stop",
  "install", "launch", "stop_app", "clear_data", "grant", "set_window", "rotate", "dark_mode", "font_scale", "build_and_run",
  "webview_targets", "webview_eval",
]

/** Minimal stdio MCP client: newline-delimited JSON-RPC (the SDK's stdio framing). */
function mcpClient(env) {
  const proc = spawn(process.execPath, [MCP], { env: { ...process.env, ...env }, stdio: ["pipe", "pipe", "pipe"] })
  let buffer = ""
  let stderr = ""
  const waiting = new Map()
  proc.stdout.on("data", (chunk) => {
    buffer += chunk
    for (let i = buffer.indexOf("\n"); i >= 0; i = buffer.indexOf("\n")) {
      const line = buffer.slice(0, i).trim()
      buffer = buffer.slice(i + 1)
      if (!line) continue
      const message = JSON.parse(line)
      waiting.get(message.id)?.(message)
      waiting.delete(message.id)
    }
  })
  proc.stderr.on("data", (chunk) => { stderr += chunk })
  let id = 0
  const request = (method, params) => new Promise((resolve, reject) => {
    const messageId = ++id
    const timer = setTimeout(() => reject(new Error(`MCP ${method} timed out. stderr: ${stderr}`)), 15_000)
    waiting.set(messageId, (message) => { clearTimeout(timer); resolve(message) })
    proc.stdin.write(JSON.stringify({ jsonrpc: "2.0", id: messageId, method, params }) + "\n")
  })
  return { proc, request, notify: (method, params) => proc.stdin.write(JSON.stringify({ jsonrpc: "2.0", method, params }) + "\n"), stderr: () => stderr }
}

test("dist/mcp.mjs answers initialize and tools/list", async () => {
  const fakeAdb = join(mkdtempSync(join(tmpdir(), "oc-mcp-adb-")), "adb")
  writeFileSync(fakeAdb, `#!/usr/bin/env node
const args = process.argv.slice(2)
if (args[0] === "devices") { console.log("List of devices attached") ; process.exit(0) }
console.error("error: device '" + (args[1] ?? "?") + "' not found")
process.exit(1)
`)
  chmodSync(fakeAdb, 0o755)
  const client = mcpClient({ OC_HELPER_ADB: fakeAdb })
  try {
    const init = await client.request("initialize", { protocolVersion: "2024-11-05", capabilities: {}, clientInfo: { name: "test", version: "0" } })
    assert.equal(init.result.serverInfo.name, "opencode-mobile-device")
    client.notify("notifications/initialized")
    const list = await client.request("tools/list", {})
    const names = list.result.tools.map((t) => t.name)
    assert.deepEqual(names, EXPECTED_TOOLS)
    const devices = await client.request("tools/call", { name: "devices", arguments: {} })
    assert.notEqual(devices.result.isError, true)
    assert.match(devices.result.content[0].text, /android: no devices/)

    // No device behind the serial: the error names the tool, the serial and the command; the server survives.
    const tap = await client.request("tools/call", { name: "tap", arguments: { serial: "emulator-9999", selector: { text: "Send" } } })
    assert.equal(tap.result.isError, true)
    const message = tap.result.content.map((c) => c.text ?? "").join("\n")
    assert.match(message, /tap/)
    assert.match(message, /emulator-9999/)
    assert.match(message, /uiautomator/)
    assert.match(message, /not found/)
    const again = await client.request("tools/call", { name: "devices", arguments: {} })
    assert.notEqual(again.result.isError, true)
    assert.match(client.stderr(), /MCP .* ready on stdio/)
  } finally {
    client.proc.kill()
  }
})
