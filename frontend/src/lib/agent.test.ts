import { describe, expect, it } from 'vitest'
import { describeAgentTransaction, nextHistory, summarizeAgentResponse } from './agent'
import type { AgentResponse, AgentTurn, CapturedTransaction } from './types'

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

const market: CapturedTransaction = {
  id: 1, operationType: 'EXPENSE', amount: 25, currency: 'EUR', account: 'Revolut', category: 'Supermercado', newBalance: 475,
  description: 'compras da semana',
}
const reply = (over: Partial<AgentResponse>): AgentResponse => ({
  status: 'ANSWERED', transcription: null, answer: null, transactions: [], remainingToday: null, ...over,
})

describe('summarizeAgentResponse', () => {
  it('sums up one registered expense with category and description', () => {
    expect(summarizeAgentResponse(reply({ answer: 'Registrei.', transactions: [market] }), 'pt')).toEqual({
      tone: 'success',
      title: 'Gasto de € 25,00 em Supermercado',
      lines: ['compras da semana · Revolut'],
    })
  })

  it('falls back to the account when there is no description', () => {
    const income = { ...market, operationType: 'INCOME' as const, category: 'Salário', description: null }
    const summary = summarizeAgentResponse(reply({ transactions: [income] }), 'en')
    expect(summary.title).toBe('Income of € 25,00 in Salário')
    expect(summary.lines).toEqual(['Revolut'])
  })

  it('lists each transaction when several were registered', () => {
    const summary = summarizeAgentResponse(reply({ transactions: [market, { ...market, id: 2, category: 'Café' }] }), 'pt')
    expect(summary.title).toBe('2 lançamentos registrados')
    expect(summary.lines).toHaveLength(2)
    expect(summary.lines[1]).toContain('em Café')
  })

  it('shows the answer for a question', () => {
    expect(summarizeAgentResponse(reply({ answer: 'Você gastou € 120,00 este mês.' }), 'pt').title).toBe('Você gastou € 120,00 este mês.')
  })

  it('flags audio it could not understand as an error', () => {
    expect(summarizeAgentResponse(reply({ status: 'NOT_UNDERSTOOD' }), 'pt').tone).toBe('error')
  })

  it('warns when it registered but the answer was cut', () => {
    const summary = summarizeAgentResponse(reply({ status: 'INTERRUPTED', transactions: [market] }), 'pt')
    expect(summary.tone).toBe('warning')
    expect(summary.lines[0]).toContain('Gasto de € 25,00 em Supermercado')
  })
})
