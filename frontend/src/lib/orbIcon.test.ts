import { describe, expect, it } from 'vitest'
import { ICON_POINTS, morphIcon, sampleIcon } from './orbIcon'

describe('sampleIcon', () => {
  it('gives every icon the same number of points, so any two can morph', () => {
    for (const mode of ['idle', 'recording', 'captured', 'busy'] as const) {
      expect(sampleIcon(mode)).toHaveLength(ICON_POINTS)
    }
    expect(sampleIcon('busy').every((p) => p.stroke === -1)).toBe(true)
    expect(new Set(sampleIcon('idle').map((p) => p.stroke)).size).toBe(3)
  })
})

describe('morphIcon', () => {
  const mic = sampleIcon('idle')
  const stop = sampleIcon('recording')

  it('starts on the old icon and ends exactly on the new one', () => {
    const start = morphIcon(mic, stop, 0)
    start.points.forEach((p, i) => {
      expect(p.x).toBeCloseTo(mic[i].x, 5)
      expect(p.y).toBeCloseTo(mic[i].y, 5)
    })
    const end = morphIcon(mic, stop, 1)
    expect(end.eased).toBe(1)
    end.points.forEach((p, i) => {
      expect(p.x).toBeCloseTo(stop[i].x, 5)
      expect(p.y).toBeCloseTo(stop[i].y, 5)
    })
  })

  it('moves gradually: halfway is between the two shapes, never a jump', () => {
    const steps = [0, 0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1].map((t) => morphIcon(mic, stop, t).points)
    for (let s = 1; s < steps.length; s++) {
      const biggest = Math.max(...steps[s].map((p, i) => Math.hypot(p.x - steps[s - 1][i].x, p.y - steps[s - 1][i].y)))
      expect(biggest).toBeLessThan(0.5)
    }
  })
})
