import { describe, expect, it } from 'vitest'
import { TOAST_MS, createToastStore, type Toast } from './toast'

describe('toast store', () => {
  it('shows a toast and removes it after its time', () => {
    const timers: { fn: () => void; ms: number }[] = []
    const store = createToastStore((fn, ms) => timers.push({ fn, ms }))
    let seen: Toast[] = []
    store.subscribe((t) => (seen = t))

    store.show({ tone: 'error', title: 'Falhou' })
    expect(seen.map((t) => t.title)).toEqual(['Falhou'])
    expect(timers[0].ms).toBe(TOAST_MS.error)

    timers[0].fn()
    expect(seen).toEqual([])
  })

  it('keeps at most three toasts', () => {
    const store = createToastStore(() => undefined)
    let seen: Toast[] = []
    store.subscribe((t) => (seen = t))
    for (const title of ['a', 'b', 'c', 'd']) store.show({ tone: 'success', title })
    expect(seen.map((t) => t.title)).toEqual(['b', 'c', 'd'])
  })

  it('dismisses on demand', () => {
    const store = createToastStore(() => undefined)
    let seen: Toast[] = []
    store.subscribe((t) => (seen = t))
    const id = store.show({ tone: 'success', title: 'ok' })
    store.dismiss(id)
    expect(seen).toEqual([])
  })
})
