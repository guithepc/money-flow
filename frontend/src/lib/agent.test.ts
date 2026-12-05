import { describe, expect, it, vi } from 'vitest'
import { describeAgentTransaction, loadSpeakPreference, nextHistory, saveSpeakPreference, speak, speechLang } from './agent'
import type { AgentTurn } from './types'

describe('nextHistory', () => {
  it('appends the question and the answer', () => {
    expect(nextHistory([], 'quanto gastei?', 'R$ 10,00.')).toEqual([
      { role: 'USER', text: 'quanto gastei?' },
      { role: 'ASSISTANT', text: 'R$ 10,00.' },
    ])
  })

  it('keeps only the most recent turns', () => {
    const long: AgentTurn[] = Array.from({ length: 6 }, (_, i) => ({ role: 'USER', text: `t${i}` }))
    const result = nextHistory(long, 'nova', 'resposta')
    expect(result).toHaveLength(6)
    expect(result.at(-1)).toEqual({ role: 'ASSISTANT', text: 'resposta' })
    expect(result[0].text).toBe('t2')
  })

  it('skips an empty answer', () => {
    expect(nextHistory([], 'oi', null)).toEqual([{ role: 'USER', text: 'oi' }])
  })
})

describe('speech', () => {
  it('maps the app language to a voice language', () => {
    expect(speechLang('pt')).toBe('pt-BR')
    expect(speechLang('en')).toBe('en-US')
  })

  it('speaks with the device voice and cancels what was playing', () => {
    class FakeUtterance {
      lang = ''
      voice: unknown = null
      text: string
      constructor(text: string) {
        this.text = text
      }
    }
    vi.stubGlobal('SpeechSynthesisUtterance', FakeUtterance)
    const synth = { speak: vi.fn(), cancel: vi.fn(), getVoices: () => [{ lang: 'pt_BR' } as SpeechSynthesisVoice] }

    expect(speak('Você gastou R$ 10,00.', 'pt', synth)).toBe(true)
    expect(synth.cancel).toHaveBeenCalled()
    const utterance = synth.speak.mock.calls[0][0] as FakeUtterance
    expect(utterance.text).toBe('Você gastou R$ 10,00.')
    expect(utterance.lang).toBe('pt-BR')
    expect(utterance.voice).toEqual({ lang: 'pt_BR' })
    vi.unstubAllGlobals()
  })

  it('does nothing without speech support', () => {
    expect(speak('oi', 'pt', undefined)).toBe(false)
  })

  it('remembers when reading aloud is turned off', () => {
    const store = new Map<string, string>()
    const storage = { getItem: (k: string) => store.get(k) ?? null, setItem: (k: string, v: string) => void store.set(k, v) }
    expect(loadSpeakPreference(storage)).toBe(true)
    saveSpeakPreference(false, storage)
    expect(loadSpeakPreference(storage)).toBe(false)
  })
})

describe('describeAgentTransaction', () => {
  it('uses the capture card text', () => {
    const message = describeAgentTransaction(
      { id: 1, operationType: 'EXPENSE', amount: 25, currency: 'BRL', account: 'Nubank', category: 'Mercado', newBalance: 475 },
      'pt',
    )
    expect(message.tone).toBe('success')
    expect(message.title).toContain('Mercado · Nubank')
  })
})
