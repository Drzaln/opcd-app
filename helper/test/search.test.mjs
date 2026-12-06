// Project content search: ripgrep/git grep/grep fallbacks, caps, case/glob options.
import { test } from "node:test"
import assert from "node:assert/strict"
import { mkdtempSync, mkdirSync, writeFileSync, rmSync } from "node:fs"
import { join } from "node:path"
import { tmpdir } from "node:os"
import { contentSearch } from "../dist/test/search.js"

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
