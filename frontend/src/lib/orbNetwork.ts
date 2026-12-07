/** Rede de pontos da esfera de voz: posições na esfera e ligações com os vizinhos. */
const POINTS = 180
const NEIGHBORS = 3

export interface OrbNode {
  /** Posição na esfera unitária. */
  x: number
  y: number
  z: number
  /** Faixa de frequência que move este ponto. */
  bin: number
  /** Fase própria do "respirar", para a forma não ser uma bola perfeita. */
  phase: number
  /** Pico atual (0..1), suavizado. */
  spike: number
}

/** Pontos bem espalhados na esfera (espiral de Fibonacci) e as ligações com os vizinhos mais próximos. */
export function buildNetwork(count = POINTS, neighbors = NEIGHBORS): { nodes: OrbNode[]; edges: [number, number][] } {
  const nodes: OrbNode[] = []
  const golden = Math.PI * (3 - Math.sqrt(5))
  for (let i = 0; i < count; i++) {
    const y = 1 - (i / (count - 1)) * 2
    const r = Math.sqrt(1 - y * y)
    const theta = golden * i
    nodes.push({
      x: Math.cos(theta) * r,
      y,
      z: Math.sin(theta) * r,
      // Espalha as faixas para que pontos vizinhos reajam a frequências diferentes.
      bin: (i * 37) % 48,
      phase: (i * 2.399) % (Math.PI * 2),
      spike: 0,
    })
  }
  const seen = new Set<string>()
  const edges: [number, number][] = []
  nodes.forEach((a, i) => {
    nodes
      .map((b, j) => ({ j, d: (a.x - b.x) ** 2 + (a.y - b.y) ** 2 + (a.z - b.z) ** 2 }))
      .filter(({ j }) => j !== i)
      .sort((p, q) => p.d - q.d)
      .slice(0, neighbors)
      .forEach(({ j }) => {
        const key = i < j ? `${i}-${j}` : `${j}-${i}`
        if (!seen.has(key)) {
          seen.add(key)
          edges.push(i < j ? [i, j] : [j, i])
        }
      })
  })
  return { nodes, edges }
}

