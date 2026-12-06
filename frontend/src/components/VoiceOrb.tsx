import { useEffect, useRef, type RefObject } from 'react'
import { buildNetwork } from '@/lib/orbNetwork'

export type OrbMode = 'idle' | 'recording' | 'captured' | 'busy'

/** Cores do tema (index.css): lime da marca, coral da gravação, verde do "captado". */
const COLORS: Record<OrbMode, [number, number, number]> = {
  idle: [226, 255, 46],
  recording: [255, 122, 107],
  captured: [61, 220, 132],
  busy: [226, 255, 46],
}

/**
 * Esfera de rede: pontos ligados como um grafo, girando devagar em 3D e com a forma
 * "respirando". Gravando, cada ponto dá um pico conforme a faixa de frequência da voz.
 */
export function VoiceOrb({
  mode,
  analyserRef,
  className,
}: {
  mode: OrbMode
  analyserRef: RefObject<AnalyserNode | null>
  className?: string
}) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null)
  const modeRef = useRef(mode)
  modeRef.current = mode

  useEffect(() => {
    const canvas = canvasRef.current
    const ctx = canvas?.getContext('2d')
    if (!canvas || !ctx) return
    const { nodes, edges } = buildNetwork()
    const reduced = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
    let frame = 0
    let last = performance.now()
    let angleY = 0
    let angleX = 0.35
    let level = 0
    let color = [...COLORS[modeRef.current]]
    let freq: Uint8Array<ArrayBuffer> | null = null
    let shownMode = modeRef.current
    let modeSince = performance.now()
    const projected = nodes.map(() => ({ x: 0, y: 0, z: 0 }))

    function resize() {
      const dpr = Math.min(window.devicePixelRatio || 1, 2)
      const { width, height } = canvas!.getBoundingClientRect()
      canvas!.width = Math.round(width * dpr)
      canvas!.height = Math.round(height * dpr)
      ctx!.setTransform(dpr, 0, 0, dpr, 0, 0)
    }
    resize()
    const observer = typeof ResizeObserver !== 'undefined' ? new ResizeObserver(resize) : null
    observer?.observe(canvas)

    function draw(now: number) {
      const dt = Math.min((now - last) / 1000, 0.05)
      last = now
      const t = now / 1000
      const currentMode = modeRef.current
      const { width, height } = canvas!.getBoundingClientRect()
      // O tamanho real pode mudar sem o observer avisar (fontes, layout): sem isto a esfera achata.
      const dpr = Math.min(window.devicePixelRatio || 1, 2)
      if (canvas!.width !== Math.round(width * dpr) || canvas!.height !== Math.round(height * dpr)) resize()
      const size = Math.min(width, height)
      const cx = width / 2
      const cy = height / 2
      // O canvas é maior que o botão: a esfera ocupa o miolo e os picos têm espaço para não cortar.
      const base = size * 0.17
      const maxRadius = size * 0.47
      if (currentMode !== shownMode) {
        shownMode = currentMode
        modeSince = now
      }

      // Lê a voz: volume geral e espectro (só gravando).
      const analyser = currentMode === 'recording' ? analyserRef.current : null
      let target = 0
      if (analyser) {
        if (!freq || freq.length !== analyser.frequencyBinCount) freq = new Uint8Array(analyser.frequencyBinCount)
        analyser.getByteFrequencyData(freq)
        let sum = 0
        for (let i = 1; i < 49; i++) sum += freq[i]
        target = Math.min(1, sum / 48 / 140)
      }
      level += (target - level) * (target > level ? 0.35 : 0.08)

      // A cor desliza entre estados em vez de trocar de uma vez.
      const goal = COLORS[currentMode]
      color = color.map((c, i) => c + (goal[i] - c) * Math.min(1, dt * 6))
      const [r, g, b] = color.map(Math.round)

      const speed = currentMode === 'busy' ? 0.9 : currentMode === 'recording' ? 0.35 + level * 0.6 : 0.18
      if (!reduced) {
        angleY += dt * speed
        angleX = 0.35 + Math.sin(t * 0.21) * 0.18
      }
      const sinY = Math.sin(angleY)
      const cosY = Math.cos(angleY)
      const sinX = Math.sin(angleX)
      const cosX = Math.cos(angleX)
      const breathe = reduced ? 0 : 1
      const swell = currentMode === 'captured' ? 0.06 : 0

      nodes.forEach((n, i) => {
        const raw = freq && analyser ? freq[1 + n.bin] / 255 : 0
        // Pico sobe rápido e desce devagar, como um medidor de áudio.
        const spikeTarget = Math.max(0, raw - 0.25) * 1.6 * (0.4 + level)
        n.spike += (spikeTarget - n.spike) * (spikeTarget > n.spike ? 0.45 : 0.12)
        // Forma orgânica: três ondas lentas deformam o raio, então nunca é uma bola perfeita.
        const wobble =
          breathe *
          (0.055 * Math.sin(n.x * 3.1 + t * 0.7 + n.phase * 0.2) +
            0.04 * Math.sin(n.y * 4.3 - t * 0.5) +
            0.035 * Math.sin(n.z * 5.2 + t * 0.9 + n.phase))
        const radius = Math.min(maxRadius, base * (1 + wobble + swell + level * 0.12 + n.spike * 0.9))
        const x = n.x * radius
        const y = n.y * radius
        const z = n.z * radius
        // Gira em Y e inclina em X.
        const x1 = x * cosY + z * sinY
        const z1 = -x * sinY + z * cosY
        const y2 = y * cosX - z1 * sinX
        const z2 = y * sinX + z1 * cosX
        const perspective = 1 / (1 - z2 / (size * 1.6))
        projected[i].x = cx + x1 * perspective
        projected[i].y = cy + y2 * perspective
        projected[i].z = z2 / base
      })

      ctx!.clearRect(0, 0, width, height)

      // Brilho de fundo que cresce com a voz.
      const glow = ctx!.createRadialGradient(cx, cy, 0, cx, cy, base * 1.6)
      glow.addColorStop(0, `rgba(${r},${g},${b},${0.1 + level * 0.18})`)
      glow.addColorStop(1, `rgba(${r},${g},${b},0)`)
      ctx!.fillStyle = glow
      ctx!.fillRect(0, 0, width, height)

      ctx!.lineWidth = 0.8
      for (const [a, c] of edges) {
        const pa = projected[a]
        const pc = projected[c]
        const depth = (pa.z + pc.z) / 2
        const alpha = 0.08 + (depth + 1.2) * 0.17 + (nodes[a].spike + nodes[c].spike) * 0.25
        ctx!.strokeStyle = `rgba(${r},${g},${b},${Math.min(0.85, Math.max(0.04, alpha))})`
        ctx!.beginPath()
        ctx!.moveTo(pa.x, pa.y)
        ctx!.lineTo(pc.x, pc.y)
        ctx!.stroke()
      }

      projected.forEach((p, i) => {
        const front = (p.z + 1.2) / 2.4
        const spike = nodes[i].spike
        const radius = 0.8 + front * 1.6 + spike * 2.2
        ctx!.fillStyle = `rgba(${r},${g},${b},${Math.min(1, 0.25 + front * 0.75 + spike)})`
        ctx!.beginPath()
        ctx!.arc(p.x, p.y, radius, 0, Math.PI * 2)
        ctx!.fill()
      })

      drawIcon(ctx!, currentMode, cx, cy, base, projected, `${r},${g},${b}`, (now - modeSince) / 1000, t, reduced)

      frame = requestAnimationFrame(draw)
    }
    frame = requestAnimationFrame(draw)

    return () => {
      cancelAnimationFrame(frame)
      observer?.disconnect()
    }
  }, [analyserRef])

  return <canvas ref={canvasRef} aria-hidden className={className} />
}

type Point = { x: number; y: number }

/** Contorno do ícone em coordenadas de -1 a 1 (y para baixo): cada traço vira uma corrente de pontos. */
function iconStrokes(mode: OrbMode): Point[][] {
  if (mode === 'recording') {
    const sq: Point[] = [
      { x: -0.42, y: -0.42 }, { x: 0, y: -0.42 }, { x: 0.42, y: -0.42 }, { x: 0.42, y: 0 },
      { x: 0.42, y: 0.42 }, { x: 0, y: 0.42 }, { x: -0.42, y: 0.42 }, { x: -0.42, y: 0 }, { x: -0.42, y: -0.42 },
    ]
    return [sq]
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
    handle.push({ x: Math.cos(a) * 0.5, y: 0.0 + Math.sin(a) * 0.5 })
  }
  return [capsule, handle, [{ x: 0, y: 0.5 }, { x: 0, y: 0.78 }]]
}

/**
 * O ícone faz parte da rede: traço fino com nós nos vértices, preso aos pontos da frente
 * da esfera por fios fracos. No "captado" o check se desenha aos poucos.
 */
function drawIcon(
  ctx: CanvasRenderingContext2D,
  mode: OrbMode,
  cx: number,
  cy: number,
  base: number,
  projected: { x: number; y: number; z: number }[],
  rgb: string,
  since: number,
  t: number,
  reduced: boolean,
) {
  const strokes = iconStrokes(mode)
  if (strokes.length === 0) return
  const scale = base * 0.5 * (mode === 'recording' ? 0.85 : 1)
  const bob = reduced ? 0 : Math.sin(t * 1.4) * base * 0.02
  const appear = Math.min(1, since / 0.35)
  // No check, a linha cresce do primeiro ao último ponto.
  const drawn = mode === 'captured' ? Math.min(1, Math.max(0, (since - 0.08) / 0.45)) : 1
  const front = projected.filter((p) => p.z > 0.35)

  ctx.save()
  ctx.globalAlpha = appear
  ctx.lineCap = 'round'
  ctx.lineJoin = 'round'
  ctx.shadowColor = `rgba(${rgb},0.8)`
  ctx.shadowBlur = 8
  for (const stroke of strokes) {
    const pts = stroke.map((p) => ({ x: cx + p.x * scale, y: cy + p.y * scale + bob }))
    const total = (pts.length - 1) * drawn
    ctx.strokeStyle = `rgba(${rgb},0.95)`
    ctx.lineWidth = 1.6
    ctx.beginPath()
    ctx.moveTo(pts[0].x, pts[0].y)
    for (let i = 1; i < pts.length; i++) {
      if (i <= total) ctx.lineTo(pts[i].x, pts[i].y)
      else {
        const f = total - (i - 1)
        if (f > 0) ctx.lineTo(pts[i - 1].x + (pts[i].x - pts[i - 1].x) * f, pts[i - 1].y + (pts[i].y - pts[i - 1].y) * f)
        break
      }
    }
    ctx.stroke()
    ctx.shadowBlur = 0
    pts.forEach((p, i) => {
      if (i > total + 0.01) return
      // Alguns vértices se ligam aos pontos mais próximos da frente da esfera.
      if (i % 3 === 0 && front.length > 0) {
        const near = front.reduce((best, q) => ((q.x - p.x) ** 2 + (q.y - p.y) ** 2 < (best.x - p.x) ** 2 + (best.y - p.y) ** 2 ? q : best))
        ctx.strokeStyle = `rgba(${rgb},0.22)`
        ctx.lineWidth = 0.7
        ctx.beginPath()
        ctx.moveTo(p.x, p.y)
        ctx.lineTo(near.x, near.y)
        ctx.stroke()
      }
      ctx.fillStyle = `rgba(${rgb},1)`
      ctx.beginPath()
      ctx.arc(p.x, p.y, 1.9, 0, Math.PI * 2)
      ctx.fill()
    })
    ctx.shadowBlur = 8
  }
  ctx.restore()
}
