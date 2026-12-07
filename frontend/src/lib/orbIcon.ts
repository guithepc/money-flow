export type OrbMode = 'idle' | 'recording' | 'captured' | 'busy'

type Point = { x: number; y: number }

/** Ponto do ícone: posição de -1 a 1 (y para baixo), o traço a que pertence (-1 = escondido) e onde fica ao longo dele. */
export type IconPoint = { x: number; y: number; stroke: number; along: number }

/** Todo ícone vira este número de pontos, para um se transformar no outro ponto a ponto. */
export const ICON_POINTS = 56
export const MORPH_SECONDS = 0.75

/** Contorno do ícone: cada traço é uma corrente de pontos. */
function iconStrokes(mode: OrbMode): Point[][] {
  if (mode === 'recording') {
    const s = 0.42 * 0.85
    return [[
      { x: -s, y: -s }, { x: s, y: -s }, { x: s, y: s }, { x: -s, y: s }, { x: -s, y: -s },
    ]]
  }
  if (mode === 'captured') {
    return [[{ x: -0.6, y: 0.02 }, { x: -0.32, y: 0.3 }, { x: -0.1, y: 0.52 }, { x: 0.25, y: 0.12 }, { x: 0.62, y: -0.42 }]]
  }
  if (mode === 'busy') return []
  // Microfone: cápsula, alça e haste.
  const capsule: Point[] = []
  for (let i = 0; i <= 6; i++) {
    const a = Math.PI + (Math.PI * i) / 6
    capsule.push({ x: Math.cos(a) * 0.26, y: -0.36 + Math.sin(a) * 0.26 })
  }
  capsule.push({ x: 0.26, y: 0.06 })
  for (let i = 0; i <= 6; i++) {
    const a = (Math.PI * i) / 6
    capsule.push({ x: Math.cos(a) * 0.26, y: 0.06 + Math.sin(a) * 0.26 })
  }
  capsule.push({ x: -0.26, y: -0.36 })
  const handle: Point[] = []
  for (let i = 0; i <= 8; i++) {
    const a = (Math.PI * i) / 8
    handle.push({ x: Math.cos(a) * 0.5, y: Math.sin(a) * 0.5 })
  }
  return [capsule, handle, [{ x: 0, y: 0.5 }, { x: 0, y: 0.78 }]]
}

const dist = (a: Point, b: Point) => Math.hypot(b.x - a.x, b.y - a.y)

/** Distribui ICON_POINTS pontos por igual ao longo do ícone; sem ícone, todos ficam escondidos no centro. */
export function sampleIcon(mode: OrbMode): IconPoint[] {
  const strokes = iconStrokes(mode)
  if (strokes.length === 0) {
    return Array.from({ length: ICON_POINTS }, (_, i) => ({ x: 0, y: 0, stroke: -1, along: i / (ICON_POINTS - 1) }))
  }
  const lengths = strokes.map((s) => s.slice(1).reduce((sum, p, i) => sum + dist(s[i], p), 0))
  const total = lengths.reduce((a, b) => a + b, 0)
  const out: IconPoint[] = []
  let left = ICON_POINTS
  strokes.forEach((stroke, si) => {
    const n = si === strokes.length - 1 ? left : Math.max(3, Math.round((ICON_POINTS * lengths[si]) / total))
    left -= n
    for (let j = 0; j < n; j++) {
      let d = (lengths[si] * j) / (n - 1)
      let k = 1
      while (k < stroke.length - 1 && d > dist(stroke[k - 1], stroke[k])) {
        d -= dist(stroke[k - 1], stroke[k])
        k++
      }
      const a = stroke[k - 1]
      const b = stroke[k]
      const f = Math.min(1, d / (dist(a, b) || 1))
      out.push({ x: a.x + (b.x - a.x) * f, y: a.y + (b.y - a.y) * f, stroke: si, along: j / (n - 1) })
    }
  })
  return out
}

const ease = (x: number) => (x < 0.5 ? 4 * x * x * x : 1 - (-2 * x + 2) ** 3 / 2)

/**
 * Leva os pontos de um ícone até o outro. `progress` vai de 0 a 1; cada ponto sai um pouco depois do
 * anterior no traço e faz uma leve curva, para a forma fluir em vez de saltar. Devolve também o
 * progresso suavizado, usado para trocar as linhas antigas pelas novas.
 */
export function morphIcon(from: IconPoint[], to: IconPoint[], progress: number): { points: IconPoint[]; eased: number } {
  const raw = Math.min(1, Math.max(0, progress))
  const points = to.map((q, i) => {
    const p = from[i] ?? q
    const local = ease(Math.min(1, Math.max(0, raw * 1.35 - q.along * 0.35)))
    const arc = Math.sin(local * Math.PI) * 0.12 * (i % 2 ? 1 : -1)
    return {
      x: p.x + (q.x - p.x) * local - (q.y - p.y) * arc,
      y: p.y + (q.y - p.y) * local + (q.x - p.x) * arc,
      stroke: q.stroke,
      along: q.along,
    }
  })
  return { points, eased: ease(raw) }
}
