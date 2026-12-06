import type { AgentResponse, AgentTurn, CapturedTransaction } from './types'
import type { Lang } from './i18n'
import { describeCapture, type CaptureMessage, type CaptureTone } from './capture'
import { formatCurrency } from './utils'

/** Quantas falas recentes vão junto com cada pergunta ("e no mês passado?" precisa da anterior). */
export const MAX_HISTORY = 6

/** Acrescenta a pergunta e a resposta e guarda só as últimas falas. */
export function nextHistory(history: AgentTurn[], question: string, answer: string | null, max = MAX_HISTORY): AgentTurn[] {
  const turns: AgentTurn[] = [...history, { role: 'USER', text: question }]
  if (answer) turns.push({ role: 'ASSISTANT', text: answer })
  return turns.slice(-max)
}

/** Cartão de uma transação registrada pelo agente: o mesmo texto da captura. */
export function describeAgentTransaction(transaction: CapturedTransaction, lang: Lang): CaptureMessage {
  return describeCapture(
    { status: 'REGISTERED', transcription: null, transaction, category: null, remainingToday: null },
    lang,
  )
}

const TEXTS = {
  pt: {
    kind: { EXPENSE: 'Gasto', INCOME: 'Entrada' },
    in: 'em',
    many: (n: number) => `${n} lançamentos registrados`,
    answered: 'Money Flow respondeu',
    interrupted: 'Registrei, mas não terminei a resposta',
    notUnderstood: 'Não entendi o áudio',
    notUnderstoodDetail: 'Fale de novo, mais perto do microfone.',
    limit: 'Limite de hoje atingido',
    limitDetail: 'Amanhã libera de novo.',
  },
  en: {
    kind: { EXPENSE: 'Expense', INCOME: 'Income' },
    in: 'in',
    many: (n: number) => `${n} transactions registered`,
    answered: 'Money Flow answered',
    interrupted: "Registered, but couldn't finish the answer",
    notUnderstood: "Didn't understand the audio",
    notUnderstoodDetail: 'Say it again, closer to the microphone.',
    limit: "Today's limit reached",
    limitDetail: 'It resets tomorrow.',
  },
} as const

/** "Gasto de € 25,00 em Supermercado" */
export function transactionHeadline(tx: CapturedTransaction, lang: Lang): string {
  const t = TEXTS[lang]
  const of = lang === 'en' ? 'of' : 'de'
  return `${t.kind[tx.operationType === 'INCOME' ? 'INCOME' : 'EXPENSE']} ${of} ${formatCurrency(tx.amount, tx.currency)} ${t.in} ${tx.category}`
}

/** "almoço com o time · Nubank" */
export function transactionDetail(tx: CapturedTransaction): string {
  const description = tx.description?.trim()
  return description ? `${description} · ${tx.account}` : tx.account
}

export interface AgentSummary {
  tone: CaptureTone
  title: string
  lines: string[]
}

/** Resumo do que o agente fez, para o aviso que aparece quando o processamento em segundo plano termina. */
export function summarizeAgentResponse(response: AgentResponse, lang: Lang): AgentSummary {
  const t = TEXTS[lang]
  const txs = response.transactions
  const txLines =
    txs.length === 1
      ? [transactionDetail(txs[0])]
      : txs.map((tx) => `${transactionHeadline(tx, lang)} · ${transactionDetail(tx)}`)
  switch (response.status) {
    case 'ANSWERED':
      if (txs.length === 1) return { tone: 'success', title: transactionHeadline(txs[0], lang), lines: txLines }
      if (txs.length > 1) return { tone: 'success', title: t.many(txs.length), lines: txLines }
      return { tone: 'success', title: response.answer?.trim() || t.answered, lines: [] }
    case 'INTERRUPTED':
      return {
        tone: 'warning',
        title: t.interrupted,
        lines: txs.length === 1 ? [`${transactionHeadline(txs[0], lang)} · ${txLines[0]}`] : txLines,
      }
    case 'LIMIT_REACHED':
      return { tone: 'warning', title: t.limit, lines: [t.limitDetail] }
    case 'NOT_UNDERSTOOD':
    default:
      return { tone: 'error', title: t.notUnderstood, lines: [t.notUnderstoodDetail] }
  }
}
