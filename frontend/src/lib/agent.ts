import type { AgentTurn, CapturedTransaction } from './types'
import type { Lang } from './i18n'
import { describeCapture, type CaptureMessage } from './capture'

/** Quantas falas recentes vão junto com cada pergunta ("e no mês passado?" precisa da anterior). */
export const MAX_HISTORY = 6

/** Acrescenta a pergunta e a resposta e guarda só as últimas falas. */
export function nextHistory(history: AgentTurn[], question: string, answer: string | null, max = MAX_HISTORY): AgentTurn[] {
  const turns: AgentTurn[] = [...history, { role: 'USER', text: question }]
  if (answer) turns.push({ role: 'ASSISTANT', text: answer })
  return turns.slice(-max)
}

export function speechLang(lang: Lang): string {
  return lang === 'en' ? 'en-US' : 'pt-BR'
}

const SPEAK_KEY = 'mf.speakAnswers'

/** Ler a resposta em voz alta vem ligado; a escolha fica no aparelho. */
export function loadSpeakPreference(storage: Pick<Storage, 'getItem'> = localStorage): boolean {
  try {
    return storage.getItem(SPEAK_KEY) !== 'off'
  } catch {
    return true
  }
}

export function saveSpeakPreference(on: boolean, storage: Pick<Storage, 'setItem'> = localStorage): void {
  try {
    storage.setItem(SPEAK_KEY, on ? 'on' : 'off')
  } catch {
    // modo privado do Safari: fica só nesta sessão
  }
}

type Synth = Pick<SpeechSynthesis, 'speak' | 'cancel' | 'getVoices'>

/** Fala a resposta com a voz do próprio aparelho (sem custo de API). Sem suporte, não faz nada. */
export function speak(
  text: string,
  lang: Lang,
  synth: Synth | undefined = typeof window !== 'undefined' ? window.speechSynthesis : undefined,
): boolean {
  if (!synth || !text.trim() || typeof SpeechSynthesisUtterance === 'undefined') return false
  synth.cancel()
  const utterance = new SpeechSynthesisUtterance(text)
  utterance.lang = speechLang(lang)
  const voice = synth.getVoices().find((v) => v.lang.replace('_', '-').startsWith(utterance.lang))
  if (voice) utterance.voice = voice
  synth.speak(utterance)
  return true
}

export function stopSpeaking(synth: Synth | undefined = typeof window !== 'undefined' ? window.speechSynthesis : undefined): void {
  synth?.cancel()
}

/** Cartão de uma transação registrada pelo agente: o mesmo texto da captura. */
export function describeAgentTransaction(transaction: CapturedTransaction, lang: Lang): CaptureMessage {
  return describeCapture(
    { status: 'REGISTERED', transcription: null, transaction, category: null, remainingToday: null },
    lang,
  )
}
