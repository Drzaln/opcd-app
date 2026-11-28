// QR wireless-debugging pairing: payload, adb / dns-sd output parsing, adb pair output.
import { test } from "node:test"
import assert from "node:assert/strict"
import {
  qrCredentials, qrPayload, parseMdnsServices, parseBrowse, parseResolve, parseAddress,
  parsePairOutput, friendlyPairError, matchDevice, serviceAddress, PAIRING_TYPE, CONNECT_TYPE,
} from "../dist/test/adbqr.js"

test("credentials use a payload-safe alphabet; payload is Android Studio's format", () => {
  for (let i = 0; i < 200; i++) {
    const c = qrCredentials()
    assert.match(c.name, /^opencode-[a-z2-9]{8}$/)
    assert.match(c.password, /^[a-z2-9]{12}$/)
    assert.doesNotMatch(c.name.slice(9) + c.password, /[;:,"\\0o1l]/)
  }
  assert.equal(qrPayload({ name: "opencode-abcd2345", password: "pqrs6789wxyz" }), "WIFI:T:ADB;S:opencode-abcd2345;P:pqrs6789wxyz;;")
})

test("adb mdns services", () => {
  const out = [
    "List of discovered mdns services",
    "opencode-abcd2345\t_adb-tls-pairing._tcp\t192.168.0.42:37099",
    "adb-10DE5B08CN0006A-x1y2z3\t_adb-tls-connect._tcp.\t192.168.0.42:41234",
    "adb-v6\t_adb-tls-connect._tcp\t[fe80::1]:5555",
    "garbage line",
    "x\t_http._tcp\t1.2.3.4:80",
    "",
  ].join("\r\n")
  assert.deepEqual(parseMdnsServices(out), [
    { name: "opencode-abcd2345", type: PAIRING_TYPE, host: "192.168.0.42", port: 37099 },
    { name: "adb-10DE5B08CN0006A-x1y2z3", type: CONNECT_TYPE, host: "192.168.0.42", port: 41234 },
    { name: "adb-v6", type: CONNECT_TYPE, host: "fe80::1", port: 5555 },
  ])
  assert.equal(serviceAddress({ host: "fe80::1", port: 5555 }), "[fe80::1]:5555")
  assert.equal(serviceAddress({ host: "192.168.0.42", port: 5555 }), "192.168.0.42:5555")
})

test("dns-sd browse / resolve / address", () => {
  const browse = [
    "Browsing for _adb-tls-pairing._tcp.local.",
    "DATE: ---Sat 28 Nov 2026---",
    " 6:20:18.993  ...STARTING...",
    "Timestamp     A/R    Flags  if Domain               Service Type         Instance Name",
    " 6:20:19.101  Add        3  15 local.               _adb-tls-pairing._tcp. opencode-abcd2345",
    " 6:20:19.101  Add        2   4 local.               _adb-tls-pairing._tcp. opencode-abcd2345",
    " 6:20:19.200  Add        2  15 local.               _adb-tls-pairing._tcp. Studio name with spaces",
    " 6:20:20.000  Rmv        0  15 local.               _adb-tls-pairing._tcp. gone-one",
  ].join("\n")
  assert.deepEqual(parseBrowse(browse, PAIRING_TYPE), ["opencode-abcd2345", "Studio name with spaces"])
  assert.deepEqual(parseBrowse(browse, CONNECT_TYPE), [])

  const resolve = [
    "Lookup opencode-abcd2345._adb-tls-pairing._tcp.local.",
    " 6:20:21.000  opencode-abcd2345._adb-tls-pairing._tcp.local. can be reached at Android-3.local.:37099 (interface 15)",
  ].join("\n")
  assert.deepEqual(parseResolve(resolve), { host: "Android-3.local", port: 37099 })
  assert.equal(parseResolve("Lookup x\n"), null)

  const addr = [
    "Timestamp     A/R  Flags         IF  Hostname                               Address                                      TTL",
    " 6:20:22.000  Add  40000002      15  Android-3.local.                       192.168.0.42                                 120",
  ].join("\n")
  assert.equal(parseAddress(addr), "192.168.0.42")
  assert.equal(parseAddress(" 6:20:22.000  Rmv  0  15  Android-3.local.  192.168.0.42  0"), null)
  assert.equal(parseAddress(" 6:20:22.000  Add  2  15  Android-3.local.  999.1.1.1  120"), null)
})

test("adb pair output decides success, not the exit code", () => {
  assert.deepEqual(parsePairOutput("Successfully paired to 192.168.0.42:37099 [guid=adb-10DE5B08CN0006A-x1y2z3]"), { ok: true, guid: "adb-10DE5B08CN0006A-x1y2z3" })
  assert.deepEqual(parsePairOutput("Successfully paired to 192.168.0.42:37099"), { ok: true, guid: null })
  assert.deepEqual(parsePairOutput("Failed: Wrong password or connection was dropped."), { ok: false, guid: null })
  assert.match(friendlyPairError("Failed: Wrong password or connection was dropped.", "x:1"), /password/)
  assert.match(friendlyPairError("error: protocol fault (couldn't read status message): Undefined error: 0", "192.168.0.42:37099"), /192\.168\.0\.42:37099.*same Wi-Fi/)
  assert.equal(friendlyPairError("", "x:1"), "Pairing failed")
})

test("connected device matched by mDNS guid or host", () => {
  const devices = [
    "List of devices attached",
    "adb-10DE5B08CN0006A-x1y2z3._adb-tls-connect._tcp device product:PD2250 model:I2219 transport_id:7",
    "192.168.0.50:5555       offline transport_id:8",
    "192.168.0.51:41234      device product:x model:Pixel transport_id:9",
  ].join("\n")
  assert.equal(matchDevice(devices, new Set(["10.0.0.1"]), "adb-10DE5B08CN0006A-x1y2z3"), "adb-10DE5B08CN0006A-x1y2z3._adb-tls-connect._tcp")
  assert.equal(matchDevice(devices, new Set(["192.168.0.51"]), null), "192.168.0.51:41234")
  assert.equal(matchDevice(devices, new Set(["192.168.0.50"]), null), null, "offline doesn't count")
  assert.equal(matchDevice(devices, new Set(["192.168.0.5"]), null), null, "host prefix needs the colon")
})
