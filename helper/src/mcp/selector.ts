// Pure uiautomator-XML + selector helpers for the MCP server.
//
// The agent gets a compact tree (bounds in dp, text/content-desc, resource-id tail, flags), never the
// raw dump: a real screen is thousands of lines of XML and mostly empty layout wrappers. Everything
// here is side-effect free so `npm test` needs no device.
//
// Selector grammar: a bare string = {"text"}, or { text?, id?, desc?, point? }. text/desc are
// case-insensitive substrings; id is a resource-id suffix (`oc.composer.send` matches
// `com.opencode.mobile:id/oc.composer.send`).

export interface Rect { x1: number; y1: number; x2: number; y2: number }
export interface Point { x: number; y: number }

export interface UiNode {
  cls: string
  pkg: string
  text: string
  desc: string
  id: string
  bounds: Rect
  clickable: boolean
  longClickable: boolean
  scrollable: boolean
  enabled: boolean
  focused: boolean
  selected: boolean
  checked: boolean | null
  children: UiNode[]
}

export type Selector = string | { text?: string; id?: string; desc?: string; point?: Point }

export interface Match { node: UiNode; depth: number; ancestors: UiNode[] }

const ENTITIES: Record<string, string> = { amp: "&", lt: "<", gt: ">", quot: "\"", apos: "'" }

export function decodeXml(value: string): string {
  return value.replace(/&(#x[0-9a-f]+|#\d+|[a-z]+);/gi, (all, name: string) => {
    if (name[0] === "#") {
      const code = name[1] === "x" || name[1] === "X" ? parseInt(name.slice(2), 16) : parseInt(name.slice(1), 10)
      return Number.isFinite(code) && code > 0 && code <= 0x10ffff ? String.fromCodePoint(code) : all
    }
    return ENTITIES[name.toLowerCase()] ?? all
  })
}

/** `[x1,y1][x2,y2]` → rect (0,0,0,0 when the attribute is missing or malformed). */
export function parseBounds(value: string): Rect {
  const m = /^\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]$/.exec(value.trim())
  if (!m) return { x1: 0, y1: 0, x2: 0, y2: 0 }
  return { x1: Number(m[1]), y1: Number(m[2]), x2: Number(m[3]), y2: Number(m[4]) }
}

const ATTR = /([\w:.-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')/g

function attrsOf(text: string): Record<string, string> {
  const attrs: Record<string, string> = {}
  for (const m of text.matchAll(ATTR)) attrs[m[1]] = decodeXml(m[2] ?? m[3] ?? "")
  return attrs
}

const bool = (v: string | undefined) => v === "true"

function nodeOf(attrs: Record<string, string>): UiNode {
  const checkable = bool(attrs.checkable)
  return {
    cls: attrs.class ?? "",
    pkg: attrs.package ?? "",
    text: attrs.text ?? "",
    desc: attrs["content-desc"] ?? "",
    id: attrs["resource-id"] ?? "",
    bounds: parseBounds(attrs.bounds ?? ""),
    clickable: bool(attrs.clickable),
    longClickable: bool(attrs["long-clickable"]),
    scrollable: bool(attrs.scrollable),
    enabled: attrs.enabled === undefined || bool(attrs.enabled),
    focused: bool(attrs.focused),
    selected: bool(attrs.selected),
    checked: checkable ? bool(attrs.checked) : null,
    children: [],
  }
}

/** Parses a `<hierarchy>` dump into a tree. Tags other than `<node>` are ignored. */
export function parseUiDump(xml: string): UiNode {
  const text = String(xml ?? "")
  const stack: UiNode[] = []
  let root: UiNode | null = null
  let i = 0
  while (i < text.length) {
    const lt = text.indexOf("<", i)
    if (lt < 0) break
    if (text.startsWith("<?", lt)) { const end = text.indexOf("?>", lt); i = end < 0 ? text.length : end + 2; continue }
    if (text.startsWith("<!--", lt)) { const end = text.indexOf("-->", lt); i = end < 0 ? text.length : end + 3; continue }
    // Find the tag's `>` without tripping over a `>` inside a quoted attribute value.
    let j = lt + 1
    let quote = ""
    for (; j < text.length; j++) {
      const ch = text[j]
      if (quote) { if (ch === quote) quote = "" }
      else if (ch === "\"" || ch === "'") quote = ch
      else if (ch === ">") break
    }
    if (j >= text.length) break
    const raw = text.slice(lt + 1, j)
    i = j + 1
    if (raw.startsWith("/")) { stack.pop(); continue }
    if (raw.startsWith("!")) continue
    const selfClosing = raw.endsWith("/")
    const body = selfClosing ? raw.slice(0, -1) : raw
    const name = /^([\w:.-]+)/.exec(body)?.[1] ?? ""
    if (name !== "node") continue
    const node = nodeOf(attrsOf(body.slice(name.length)))
    const parent = stack[stack.length - 1]
    if (parent) parent.children.push(node)
    else if (!root) root = node
    else root.children.push(node)
    if (!selfClosing) stack.push(node)
  }
  if (!root) throw new Error("The UI dump had no <node> elements")
  return root
}

/** The `<hierarchy>…</hierarchy>` part of a command's output (`uiautomator dump` adds notices). */
export function extractUiXml(output: string): string | null {
  const start = output.indexOf("<hierarchy")
  if (start < 0) return null
  const end = output.indexOf("</hierarchy>", start)
  return end < 0 ? null : output.slice(start, end + "</hierarchy>".length)
}

export function isVisible(node: UiNode): boolean {
  return node.bounds.x2 > node.bounds.x1 && node.bounds.y2 > node.bounds.y1
}

export function centerOf(node: UiNode): Point {
  const { x1, y1, x2, y2 } = node.bounds
  return { x: Math.round((x1 + x2) / 2), y: Math.round((y1 + y2) / 2) }
}

function inside(node: UiNode, p: Point): boolean {
  const b = node.bounds
  return p.x >= b.x1 && p.x < b.x2 && p.y >= b.y1 && p.y < b.y2
}

const norm = (s: string) => s.replace(/\s+/g, " ").trim().toLowerCase()

function contains(haystack: string, needle: string): boolean {
  const n = norm(needle)
  return n.length > 0 && norm(haystack).includes(n)
}

export function parseSelector(input: unknown): Selector {
  if (typeof input === "string") {
    const s = input.trim()
    if (!s) throw new Error("Selector can't be empty")
    return s
  }
  if (input && typeof input === "object" && !Array.isArray(input)) {
    const o = input as Record<string, unknown>
    const point = o.point as Record<string, unknown> | undefined
    if (point && typeof point === "object") {
      const x = Number(point.x)
      const y = Number(point.y)
      if (!Number.isFinite(x) || !Number.isFinite(y)) throw new Error("Selector point needs numeric x and y")
      return { point: { x: Math.round(x), y: Math.round(y) } }
    }
    const out: { text?: string; id?: string; desc?: string } = {}
    for (const key of ["text", "id", "desc"] as const) {
      const v = o[key]
      if (typeof v === "string" && v.trim()) out[key] = v.trim()
    }
    if (out.text || out.id || out.desc) return out
  }
  throw new Error("Selector needs text, id, desc or point")
}

export function selectorLabel(sel: Selector): string {
  if (typeof sel === "string") return `text "${sel}"`
  if (sel.point) return `point (${sel.point.x},${sel.point.y})`
  return `{${Object.entries(sel).map(([k, v]) => `${k}:"${v}"`).join(" ")}}`
}

export function matchesSelector(node: UiNode, sel: Selector): boolean {
  if (typeof sel === "string") return contains(node.text, sel)
  if (sel.point) return inside(node, sel.point)
  if (sel.text != null && !contains(node.text, sel.text)) return false
  if (sel.desc != null && !contains(node.desc, sel.desc)) return false
  if (sel.id != null) {
    const wanted = norm(sel.id)
    const id = norm(node.id)
    if (!id.endsWith(wanted)) return false
  }
  return true
}

/** Every match with its depth and ancestor chain, document order. A point selector keeps only the
 * deepest node under it (the one that would actually receive a tap). */
export function findMatches(root: UiNode, sel: Selector): Match[] {
  const out: Match[] = []
  const visit = (node: UiNode, depth: number, ancestors: UiNode[]) => {
    if (matchesSelector(node, sel)) out.push({ node, depth, ancestors })
    for (const child of node.children) visit(child, depth + 1, [...ancestors, node])
  }
  visit(root, 0, [])
  if (typeof sel !== "string" && sel.point) {
    let best: Match | null = null
    for (const m of out) if (!best || m.depth >= best.depth) best = m
    return best ? [best] : []
  }
  return out
}

/** Collapses the same element matched more than once (parent + child with merged text), keeping the
 * clickable variant when one of them is. */
export function dedupeMatches(matches: Match[]): Match[] {
  const byKey = new Map<string, Match>()
  const order: string[] = []
  for (const m of matches) {
    const b = m.node.bounds
    // The id is part of neither side when Compose merges a clickable parent with its text child.
    const key = `${b.x1},${b.y1},${b.x2},${b.y2}|${m.node.text}|${m.node.desc}`
    const prev = byKey.get(key)
    if (!prev) {
      byKey.set(key, m)
      order.push(key)
      continue
    }
    const prevClick = prev.node.clickable || prev.node.longClickable
    const nextClick = m.node.clickable || m.node.longClickable
    if (nextClick && !prevClick) byKey.set(key, m)
  }
  return order.map((key) => byKey.get(key)!)
}

/** The class tail, without the framework's package: `android.widget.Button` → `Button`. */
export function shortClass(cls: string): string {
  const short = cls.replace(/^(android\.widget|android\.view|android\.app|androidx\.compose\.ui\.platform|androidx\.compose\.ui)\./, "")
  return short || "Node"
}

/** `com.opencode.mobile:id/oc.composer.send` → `oc.composer.send`. */
export function shortId(id: string): string {
  const slash = id.lastIndexOf("/")
  return slash >= 0 ? id.slice(slash + 1) : id
}

const pxToDp = (px: number, density: number) => Math.round(px * 160 / density)

function clip(text: string, max: number): string {
  const one = text.replace(/\s+/g, " ").trim()
  return one.length > max ? `${one.slice(0, Math.max(0, max - 1))}…` : one
}

export interface FormatOptions { density?: number; maxText?: number }

export function describeNode(node: UiNode, opts: FormatOptions = {}): string {
  const density = opts.density && opts.density > 0 ? opts.density : 0
  const maxText = opts.maxText ?? 80
  const b = node.bounds
  const size = `${b.x2 - b.x1}×${b.y2 - b.y1}`
  const box = density
    ? `${pxToDp(b.x1, density)},${pxToDp(b.y1, density)} ${pxToDp(b.x2 - b.x1, density)}×${pxToDp(b.y2 - b.y1, density)}`
    : `${b.x1},${b.y1} ${size}`
  let line = shortClass(node.cls)
  if (node.text) line += ` "${clip(node.text, maxText)}"`
  if (node.desc && node.desc !== node.text) line += ` desc:"${clip(node.desc, maxText)}"`
  if (node.id) line += ` #${shortId(node.id)}`
  line += ` [${box}]`
  if (node.clickable) line += " click"
  if (node.longClickable) line += " long"
  if (node.scrollable) line += " scroll"
  if (!node.enabled) line += " disabled"
  if (node.focused) line += " focus"
  if (node.selected) line += " selected"
  if (node.checked === true) line += " checked"
  return line
}

export interface TreeFormat { text: string; nodes: number; hidden: number }

/** Indented one-node-per-line tree, capped at `maxNodes` (the rest is reported as a count). */
export function formatTree(root: UiNode, opts: FormatOptions & { maxNodes?: number } = {}): TreeFormat {
  const maxNodes = Math.max(1, opts.maxNodes ?? 200)
  const lines: string[] = []
  let total = 0
  const walk = (node: UiNode, depth: number) => {
    total++
    if (lines.length < maxNodes) lines.push(`${"  ".repeat(depth)}${describeNode(node, opts)}`)
    for (const child of node.children) walk(child, depth + 1)
  }
  walk(root, 0)
  const hidden = Math.max(0, total - lines.length)
  if (hidden) lines.push(`… ${hidden} more node${hidden === 1 ? "" : "s"} (narrow with ui_dump selector)`)
  return { text: lines.join("\n"), nodes: lines.length, hidden }
}

/** Keeps matching nodes and their ancestors (so the agent still sees where the match lives). */
export function filterTree(root: UiNode, sel: Selector): { root: UiNode | null; matched: number } {
  const matches = findMatches(root, sel)
  if (!matches.length) return { root: null, matched: 0 }
  const keep = new Set<UiNode>()
  for (const m of matches) {
    keep.add(m.node)
    for (const a of m.ancestors) keep.add(a)
  }
  const clone = (node: UiNode): UiNode | null => {
    const children = node.children.map(clone).filter(Boolean) as UiNode[]
    if (!keep.has(node) && children.length === 0) return null
    return { ...node, children }
  }
  return { root: clone(root), matched: matches.length }
}

/** `ui_dump` output: the filtered tree, or the whole tree when there is no selector. */
export function dumpTree(root: UiNode, opts: FormatOptions & { maxNodes?: number; selector?: Selector } = {}): { text: string; matched: number } {
  if (!opts.selector) return { ...formatTree(root, opts), matched: 0 }
  const filtered = filterTree(root, opts.selector)
  if (!filtered.root) return { text: `No node matches ${selectorLabel(opts.selector)}`, matched: 0 }
  return { ...formatTree(filtered.root, opts), matched: filtered.matched }
}

export interface CandidateList { text: string; tap: Point | null }

/** Human-readable candidates for a failed/ambiguous tap, with the tap point each would use. */
export function candidateList(matches: Match[], opts: FormatOptions & { max?: number } = {}): CandidateList {
  const max = opts.max ?? 6
  const lines: string[] = []
  let first: Point | null = null
  for (const { node } of matches.slice(0, max)) {
    const p = centerOf(node)
    first ??= p
    lines.push(`- ${describeNode(node, opts)} tap(${p.x},${p.y})`)
  }
  if (matches.length > max) lines.push(`… ${matches.length - max} more`)
  return { text: lines.join("\n"), tap: first }
}

/** Selects exactly one element (tap/long_press): dedupes nested duplicates, prefers clickable nodes. */
export function chooseNode(root: UiNode, sel: Selector, opts: FormatOptions = {}): UiNode {
  const matches = dedupeMatches(findMatches(root, sel).filter((m) => isVisible(m.node)))
  if (!matches.length) throw new Error(`No visible node matches ${selectorLabel(sel)}`)
  if (matches.length === 1) return matches[0].node
  const clickable = matches.filter((m) => m.node.clickable)
  if (clickable.length === 1) return clickable[0].node
  const list = candidateList(clickable.length ? clickable : matches, opts)
  const count = clickable.length || matches.length
  throw new Error(`${count} nodes match ${selectorLabel(sel)} — refine the selector:\n${list.text}`)
}
