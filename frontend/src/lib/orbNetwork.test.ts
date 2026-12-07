import { describe, expect, it } from 'vitest'
import { buildNetwork } from './orbNetwork'

describe('buildNetwork', () => {
  it('puts every point on the unit sphere and links each one', () => {
    const { nodes, edges } = buildNetwork(60, 3)
    expect(nodes).toHaveLength(60)
    for (const n of nodes) expect(Math.hypot(n.x, n.y, n.z)).toBeCloseTo(1, 5)
    const linked = new Set(edges.flat())
    expect(linked.size).toBe(60)
    // Sem ligações repetidas.
    expect(new Set(edges.map(([a, b]) => `${a}-${b}`)).size).toBe(edges.length)
  })
})
