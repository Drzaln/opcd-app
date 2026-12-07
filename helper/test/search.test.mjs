// Project content search: ripgrep/git grep/grep fallbacks, caps, case/glob options, cancellation.
import { test } from "node:test"
import assert from "node:assert/strict"
import { chmodSync, existsSync, mkdtempSync, mkdirSync, writeFileSync, rmSync } from "node:fs"
import { join } from "node:path"
import { tmpdir } from "node:os"
import { cancelSearch, contentSearch } from "../dist/test/search.js"

function fixture() {
  const root = mkdtempSync(join(tmpdir(), "oc-search-"))
  writeFileSync(join(root, "a.ts"), "const needle = 1\nsecond line\n")
  writeFileSync(join(root, "b.md"), "Needle and needle\n")
  mkdirSync(join(root, "src"))
  writeFileSync(join(root, "src", "c.ts"), "export const x = 'needle'\n")
  return root
}

test("finds matches across files, case-insensitively", async () => {
  const root = fixture()
  try {
    const result = await contentSearch(root, "needle")
    assert.ok(result.matches.length >= 3, JSON.stringify(result))
    assert.ok(result.files >= 3)
    assert.ok(["rg", "git-grep", "grep"].includes(result.engine))
  } finally {
    rmSync(root, { recursive: true, force: true })
  }
})

test("case-sensitive and glob filters", async () => {
  const root = fixture()
  try {
    const sensitive = await contentSearch(root, "Needle", { caseSensitive: true })
    assert.ok(sensitive.matches.every((m) => m.text.includes("Needle")))
    const tsOnly = await contentSearch(root, "needle", { glob: "*.ts" })
    assert.ok(tsOnly.matches.every((m) => m.file.endsWith(".ts")), JSON.stringify(tsOnly))
  } finally {
    rmSync(root, { recursive: true, force: true })
  }
})

test("caps results and marks truncation", async () => {
  const root = fixture()
  try {
    const result = await contentSearch(root, "needle", { maxResults: 1 })
    assert.equal(result.matches.length, 1)
    assert.equal(result.truncated, true)
  } finally {
    rmSync(root, { recursive: true, force: true })
  }
})

test("rejects empty and oversized queries", async () => {
  const root = fixture()
  try {
    await assert.rejects(() => contentSearch(root, "   "))
    await assert.rejects(() => contentSearch(root, "x".repeat(501)))
  } finally {
    rmSync(root, { recursive: true, force: true })
  }
})

test("cancel kills the in-flight search child and reports truncation", async () => {
  const bin = mkdtempSync(join(tmpdir(), "oc-search-bin-"))
  const marker = join(bin, "killed")
  const ready = join(bin, "ready")
  const fakeRg = join(bin, "rg")
  writeFileSync(fakeRg, `#!/usr/bin/env node
const { writeFileSync } = require("node:fs")
writeFileSync(${JSON.stringify(ready)}, "")
process.once("SIGTERM", () => {
  writeFileSync(${JSON.stringify(marker)}, "")
  process.removeAllListeners("SIGTERM")
  process.kill(process.pid, "SIGTERM")
})
setTimeout(() => {}, 10000)
`)
  chmodSync(fakeRg, 0o755)
  const oldPath = process.env.PATH
  process.env.PATH = `${bin}:${oldPath}`
  const root = fixture()
  try {
    const pendingSearch = contentSearch(root, "needle", { token: "cancel-test" })
    // Wait until the fake rg is actually running (spawn can be slower than a fixed sleep).
    for (let i = 0; i < 200 && !existsSync(ready); i++) await new Promise((resolve) => setTimeout(resolve, 25))
    assert.ok(existsSync(ready), "the fake rg started")
    cancelSearch("cancel-test")
    const result = await pendingSearch
    assert.equal(result.engine, "rg")
    assert.equal(result.matches.length, 0)
    assert.equal(result.truncated, true)
    for (let i = 0; i < 20 && !existsSync(marker); i++) await new Promise((resolve) => setTimeout(resolve, 50))
    assert.ok(existsSync(marker), "the rg process was terminated")
  } finally {
    process.env.PATH = oldPath
    rmSync(root, { recursive: true, force: true })
    rmSync(bin, { recursive: true, force: true })
  }
})
