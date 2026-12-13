// Pure two-finger pinch geometry and scrcpy control-message encoding. No I/O: the MCP tool in
// src/mcp.ts starts a control-only scrcpy-server and plays these frames on its socket.
//
// `adb input` has no multi-touch, so a pinch must go through scrcpy's INJECT_TOUCH_EVENT messages: one
// per pointer, with the pointer id in the 8-byte field. scrcpy's server turns a second DOWN into
// ACTION_POINTER_DOWN itself and forces buttons=0 for fingers.

export interface Point { x: number; y: number }
export interface Size { width: number; height: number }

export const TOUCH_DOWN = 0
export const TOUCH_UP = 1
export const TOUCH_MOVE = 2
export type TouchAction = typeof TOUCH_DOWN | typeof TOUCH_UP | typeof TOUCH_MOVE

export const PINCH_DEFAULTS = { startDistance: 200, endDistance: 600, angle: 0, durationMs: 300 } as const
export const PINCH_LIMITS = { minDistance: 1, maxDistance: 4000, minDurationMs: 50, maxDurationMs: 5000, maxSteps: 24 } as const

/** scrcpy wire values (control_msg.h). */
const TYPE_INJECT_TOUCH = 2
const PRESSURE_FULL = 0xffff
const PRESSURE_NONE = 0

export interface PinchInput {
  center?: { x?: unknown; y?: unknown } | null
  startDistance?: unknown
  endDistance?: unknown
  angle?: unknown
  durationMs?: unknown
}

export interface PinchTouch { pointer: number; action: TouchAction; x: number; y: number }
export interface PinchFrame { atMs: number; touches: PinchTouch[] }

export interface PinchPlan {
  center: Point
  startDistance: number
  endDistance: number
  angle: number
  durationMs: number
  steps: number
  start: [Point, Point]
  end: [Point, Point]
  frames: PinchFrame[]
  /** Frames with a finger moved back to the screen edge because an end point left the display. */
  clampedFrames: number
}

const numberOr = (value: unknown, fallback: number, name: string): number => {
  if (value == null || value === "") return fallback
  const n = Number(value)
  if (!Number.isFinite(n)) throw new Error(`${name} must be a number`)
  return n
}

const distanceOf = (value: unknown, fallback: number, name: string): number => {
  const n = numberOr(value, fallback, name)
  if (n < PINCH_LIMITS.minDistance || n > PINCH_LIMITS.maxDistance) {
    throw new Error(`${name} must be between ${PINCH_LIMITS.minDistance} and ${PINCH_LIMITS.maxDistance} px`)
  }
  return n
}

const screenPoint = (p: Point): Point => ({ x: Math.round(p.x), y: Math.round(p.y) })

function inside(p: Point, size: Size): boolean {
  return p.x >= 0 && p.x < size.width && p.y >= 0 && p.y < size.height
}

/** Clamps a rounded point into the display and counts it when it moved. */
function clampPoint(p: Point, size: Size): { point: Point; moved: boolean } {
  const point = {
    x: Math.min(size.width - 1, Math.max(0, p.x)),
    y: Math.min(size.height - 1, Math.max(0, p.y)),
  }
  return { point, moved: point.x !== p.x || point.y !== p.y }
}

/**
 * Normalizes a pinch request against the display: defaults (screen centre, 200→600 px, 0°, 300 ms),
 * a bounds-checked centre, start points that must land on-screen, and linear frames at 0…durationMs.
 * End and intermediate points that leave the display are clamped to its edge and counted.
 */
export function pinchPlan(size: Size, input: PinchInput = {}): PinchPlan {
  if (!(size.width > 0) || !(size.height > 0)) throw new Error("the screen size is unknown")
  const fallbackCenter = { x: Math.round(size.width / 2), y: Math.round(size.height / 2) }
  let center = fallbackCenter
  if (input.center != null) {
    const raw = input.center
    const x = numberOr(raw.x, NaN, "center.x")
    const y = numberOr(raw.y, NaN, "center.y")
    if (!Number.isFinite(x) || !Number.isFinite(y)) throw new Error("center needs numeric x and y")
    center = { x: Math.round(x), y: Math.round(y) }
    if (!inside(center, size)) {
      throw new Error(`center (${center.x},${center.y}) is outside the ${size.width}×${size.height} screen`)
    }
  }
  const startDistance = distanceOf(input.startDistance, PINCH_DEFAULTS.startDistance, "startDistance")
  const endDistance = distanceOf(input.endDistance, PINCH_DEFAULTS.endDistance, "endDistance")
  const angle = ((numberOr(input.angle, PINCH_DEFAULTS.angle, "angle") % 360) + 360) % 360
  const durationMs = Math.min(PINCH_LIMITS.maxDurationMs, Math.max(PINCH_LIMITS.minDurationMs, Math.round(numberOr(input.durationMs, PINCH_DEFAULTS.durationMs, "durationMs"))))
  const steps = Math.max(4, Math.min(PINCH_LIMITS.maxSteps, Math.round(durationMs / 30)))

  const rad = (angle * Math.PI) / 180
  const ux = Math.cos(rad)
  const uy = Math.sin(rad)
  const pointsAt = (distance: number): [Point, Point] => {
    const half = distance / 2
    return [
      { x: center.x - ux * half, y: center.y - uy * half },
      { x: center.x + ux * half, y: center.y + uy * half },
    ]
  }

  const rawStart = pointsAt(startDistance).map(screenPoint) as [Point, Point]
  for (const p of rawStart) {
    if (!inside(p, size)) {
      throw new Error(
        `start points (${rawStart[0].x},${rawStart[0].y}) and (${rawStart[1].x},${rawStart[1].y}) are outside the ${size.width}×${size.height} screen — move center or lower startDistance`,
      )
    }
  }

  let clampedFrames = 0
  const scale = (distance: number): [Point, Point] => {
    const [a, b] = pointsAt(distance).map(screenPoint) as [Point, Point]
    const ca = clampPoint(a, size)
    const cb = clampPoint(b, size)
    if (ca.moved || cb.moved) clampedFrames++
    return [ca.point, cb.point]
  }

  const end = scale(endDistance)
  const frames: PinchFrame[] = []
  const frame = (atMs: number, action: TouchAction, points: [Point, Point]) => {
    frames.push({
      atMs,
      touches: [
        { pointer: 1, action, x: points[0].x, y: points[0].y },
        { pointer: 2, action, x: points[1].x, y: points[1].y },
      ],
    })
  }
  frame(0, TOUCH_DOWN, rawStart)
  for (let i = 1; i < steps; i++) {
    const t = i / steps
    frame(Math.round(durationMs * t), TOUCH_MOVE, scale(startDistance + (endDistance - startDistance) * t))
  }
  frame(durationMs, TOUCH_UP, end)

  return {
    center,
    startDistance,
    endDistance,
    angle,
    durationMs,
    steps,
    start: rawStart,
    end,
    frames,
    clampedFrames,
  }
}

/**
 * One 32-byte scrcpy INJECT_TOUCH_EVENT for a finger: action 0 down / 1 up / 2 move, pointer id,
 * the point and the display size, full pressure (0 on up) and no mouse buttons. The server converts a
 * second finger's DOWN/UP to ACTION_POINTER_DOWN/UP and ignores buttons for non-mouse pointers.
 */
export function scrcpyTouchMessage(action: TouchAction, pointer: number, point: Point, size: Size): Buffer {
  if (action !== TOUCH_DOWN && action !== TOUCH_UP && action !== TOUCH_MOVE) throw new Error("touch action must be down (0), up (1) or move (2)")
  if (!Number.isInteger(pointer) || pointer < 0) throw new Error("pointer must be a non-negative integer")
  if (!Number.isFinite(point.x) || !Number.isFinite(point.y)) throw new Error("point needs numeric x and y")
  if (!(size.width > 0 && size.width <= 0xffff && size.height > 0 && size.height <= 0xffff)) throw new Error("screen size must be 1–65535 px")
  const b = Buffer.alloc(32)
  b.writeUInt8(TYPE_INJECT_TOUCH, 0)
  b.writeUInt8(action, 1)
  b.writeBigUInt64BE(BigInt(pointer), 2)
  b.writeInt32BE(Math.round(point.x), 10)
  b.writeInt32BE(Math.round(point.y), 14)
  b.writeUInt16BE(size.width, 18)
  b.writeUInt16BE(size.height, 20)
  b.writeUInt16BE(action === TOUCH_UP ? PRESSURE_NONE : PRESSURE_FULL, 22)
  b.writeUInt32BE(0, 24) // action button: none (fingers have no buttons)
  b.writeUInt32BE(0, 28) // buttons: none
  return b
}

/** `dumpsys window displays` → the current (rotated) display size; null when the format is unexpected. */
export function parseDisplaySize(text: string): Size | null {
  const m = /\bcur=(\d{1,5})x(\d{1,5})\b/.exec(text)
  if (!m) return null
  const width = Number(m[1])
  const height = Number(m[2])
  return width > 0 && height > 0 ? { width, height } : null
}
