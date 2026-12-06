import { useEffect, useRef, useState, type FormEvent } from 'react'
import { LayoutGrid, Loader2, Pencil, SendHorizontal, Undo2 } from 'lucide-react'
import { EditTransactionDialog } from '@/components/EditTransactionDialog'
import { VoiceOrb, type OrbMode } from '@/components/VoiceOrb'
import { LogoMark } from '@/components/Logo'
import { ApiError, agentApi, captureApi, categoriesApi, transactionsApi } from '@/lib/api'
import { describeAgentTransaction, nextHistory, summarizeAgentResponse } from '@/lib/agent'
import { toasts } from '@/lib/toast'
import {
  describeCapture,
  formatElapsed,
  pickRecordingMimeType,
  todayIso,
  type CaptureMessage,
} from '@/lib/capture'
import type { AgentResponse, AgentTurn, CaptureResponse, Transaction } from '@/lib/types'
import { useLanguage } from '@/lib/i18n'
import { cn } from '@/lib/utils'

/** Gravações mais longas param sozinhas: uma frase de gasto cabe folgada nisso. */
const MAX_RECORDING_SECONDS = 30

/** Quanto tempo o check de "áudio captado" fica no botão antes de voltar ao microfone. */
const CAPTURED_MS = 1400

/** 'sending' só no onboarding: fora dele o envio roda em segundo plano e a tela fica livre. */
type Phase = 'idle' | 'recording' | 'sending'

/**
 * Uma troca do chat: a fala da pessoa (à direita) e a resposta do Money Flow (à esquerda).
 * Vive só em memória: ao sair da tela, o chat recomeça.
 */
interface ChatTurn {
  id: number
  /** Texto da pessoa. Áudio: null até a transcrição voltar junto com a resposta. */
  question: string | null
  status: 'pending' | 'done' | 'error'
  response?: AgentResponse
  undoneIds: number[]
  /** Erro: reenvia a mesma mensagem. */
  retry?: () => void
  errorText?: string
}

interface Result {
  response: CaptureResponse
  /** A frase que gerou o resultado (digitada ou transcrita): reenviada depois de criar a categoria. */
  sentence: string
  undone?: boolean
}

const LIMIT_REACHED: CaptureResponse = {
  status: 'LIMIT_REACHED',
  transcription: null,
  transaction: null,
  category: null,
  remainingToday: 0,
}

const UI = {
  pt: {
    dashboard: 'Painel',
    skip: 'Pular',
    lastStep: 'Último passo',
    finish: 'Pronto! Ir para o app',
    eyebrow: 'Registrar',
    title: 'Fale o gasto',
    subtitle: '“gastei 25 no supermercado”. A categoria e a conta eu descubro.',
    record: 'Gravar',
    stop: 'Parar e enviar',
    recording: (time: string) => `Gravando ${time} · toque para enviar`,
    sending: 'Registrando…',
    tapToSpeak: 'Toque para falar',
    undone: 'Desfeito. O saldo voltou.',
    heard: (text: string) => `Ouvi: “${text}”`,
    undo: 'Desfazer',
    edit: 'Editar',
    createAndRegister: (name: string) => `Criar “${name}” e registrar`,
    placeholder: 'ou escreva: gastei 25 no supermercado',
    typeLabel: 'Escrever o gasto',
    send: 'Enviar',
    sendFailed: 'Não consegui registrar agora.',
    checkInternet: 'Confira a internet e tente de novo.',
    noRecorder: 'Este navegador não grava áudio aqui.',
    httpsOnly: 'O microfone só funciona em HTTPS. Escreva a frase abaixo.',
    micBlocked: 'Microfone bloqueado.',
    micBlockedHelp: 'Libere o microfone para este site nos ajustes do Safari, ou escreva a frase.',
    nothingHeard: 'Não captei nada.',
    nothingHeardHelp: 'Toque, fale o gasto e toque de novo para enviar.',
    undoFailed: 'Não consegui desfazer.',
    undoFailedHelp: 'Tente de novo ou apague pelo painel.',
    editMissing: 'Não achei essa transação.',
    editMissingHelp: 'Ela pode ter sido apagada pelo painel.',
    editFailed: 'Não consegui abrir a edição.',
    createFailed: (name: string) => `Não consegui criar “${name}”.`,
    agentEyebrow: 'Money Flow',
    agentTitle: 'Pergunte ou registre',
    agentSubtitle: '“com o que gastei mais este mês?” ou “gastei 25 no mercado”.',
    agentPlaceholder: 'ou escreva: quanto gastei este mês?',
    agentTypeLabel: 'Escrever para o Money Flow',
    you: (text: string) => `Você: “${text}”`,
    answerFailed: 'Não consegui responder agora.',
    aiPaused: 'O assistente está pausado por hoje. Você ainda pode registrar pela tela de transações.',
    notUnderstoodAgent: 'Não captei nada. Fale de novo, mais perto do microfone.',
    interrupted: 'Registrei, mas não consegui terminar a resposta. Confira abaixo.',
    captured: 'Captado! Pode seguir, eu aviso quando terminar.',
    sent: 'Enviado! Eu aviso quando terminar.',
    processing: (n: number) => (n === 1 ? 'Processando em segundo plano…' : `Processando ${n} em segundo plano…`),
    retry: 'Tentar de novo',
    transcribing: 'Transcrevendo…',
  },
  en: {
    dashboard: 'Dashboard',
    skip: 'Skip',
    lastStep: 'Last step',
    finish: 'Done! Go to the app',
    eyebrow: 'Register',
    title: 'Say the expense',
    subtitle: '“spent 25 at the supermarket”. I figure out the category and the account.',
    record: 'Record',
    stop: 'Stop and send',
    recording: (time: string) => `Recording ${time} · tap to send`,
    sending: 'Registering…',
    tapToSpeak: 'Tap to speak',
    undone: 'Undone. The balance is back.',
    heard: (text: string) => `I heard: “${text}”`,
    undo: 'Undo',
    edit: 'Edit',
    createAndRegister: (name: string) => `Create “${name}” and register`,
    placeholder: 'or type: spent 25 at the supermarket',
    typeLabel: 'Type the expense',
    send: 'Send',
    sendFailed: "Couldn't register it right now.",
    checkInternet: 'Check your connection and try again.',
    noRecorder: "This browser can't record audio here.",
    httpsOnly: 'The microphone only works over HTTPS. Type the sentence below.',
    micBlocked: 'Microphone blocked.',
    micBlockedHelp: 'Allow the microphone for this site in Safari settings, or type the sentence.',
    nothingHeard: "I didn't catch anything.",
    nothingHeardHelp: 'Tap, say the expense and tap again to send.',
    undoFailed: "Couldn't undo it.",
    undoFailedHelp: 'Try again or delete it from the dashboard.',
    editMissing: "Couldn't find that transaction.",
    editMissingHelp: 'It may have been deleted from the dashboard.',
    editFailed: "Couldn't open the editor.",
    createFailed: (name: string) => `Couldn't create “${name}”.`,
    agentEyebrow: 'Money Flow',
    agentTitle: 'Ask or register',
    agentSubtitle: '“what did I spend the most on this month?” or “spent 25 at the supermarket”.',
    agentPlaceholder: 'or type: how much did I spend this month?',
    agentTypeLabel: 'Type to Money Flow',
    you: (text: string) => `You: “${text}”`,
    answerFailed: "Couldn't answer right now.",
    aiPaused: 'The assistant is paused for today. You can still add transactions from the transactions screen.',
    notUnderstoodAgent: "I didn't catch anything. Say it again, closer to the microphone.",
    interrupted: "I registered it but couldn't finish the answer. Check below.",
    captured: "Got it! Carry on, I'll let you know when it's done.",
    sent: "Sent! I'll let you know when it's done.",
    processing: (n: number) => (n === 1 ? 'Processing in the background…' : `Processing ${n} in the background…`),
    retry: 'Try again',
    transcribing: 'Transcribing…',
  },
} as const

/** Mensagem de falha que não veio do leitor (rede, microfone, servidor). */
function failure(title: string, detail?: string): CaptureMessage {
  return { tone: 'error', title, detail }
}

/**
 * Tela principal do PWA: toca no microfone, fala o gasto e ele é registrado na hora,
 * com Desfazer e Editar à mão. Também aceita a frase digitada.
 */
interface OnboardingMode {
  /** Primeiro gasto registrado: segue para o app (o backend já concluiu o onboarding). */
  onFinished: () => void
  onSkip: () => void
}

export function Capture({ onOpenDashboard, onboarding }: { onOpenDashboard: () => void; onboarding?: OnboardingMode }) {
  const { lang } = useLanguage()
  const ui = UI[lang]
  const [phase, setPhase] = useState<Phase>('idle')
  const [elapsed, setElapsed] = useState(0)
  const [text, setText] = useState('')
  const [result, setResult] = useState<Result | null>(null)
  const [error, setError] = useState<CaptureMessage | null>(null)
  const [busy, setBusy] = useState(false)
  const [editing, setEditing] = useState<Transaction | null>(null)
  /** Fora do onboarding a tela conversa com o agente; no onboarding, registra o primeiro gasto direto. */
  const agentMode = !onboarding
  const [history, setHistory] = useState<AgentTurn[]>([])
  const [turns, setTurns] = useState<ChatTurn[]>([])
  const chatEndRef = useRef<HTMLDivElement | null>(null)
  /** Fora da tela o chat não aparece: aí o resultado vira um aviso. */
  const mountedRef = useRef(true)
  /** Check de "captado" no botão: a chave muda a cada envio para a animação tocar de novo. */
  const [captured, setCaptured] = useState<{ key: number; typed: boolean } | null>(null)
  /** Mensagens ainda processando em segundo plano. */
  const [pending, setPending] = useState(0)

  const recorderRef = useRef<MediaRecorder | null>(null)
  const timerRef = useRef<number | null>(null)
  const capturedTimerRef = useRef<number | null>(null)
  /** Lê o volume da voz para a esfera reagir enquanto grava. */
  const audioCtxRef = useRef<AudioContext | null>(null)
  const analyserRef = useRef<AnalyserNode | null>(null)

  useEffect(() => {
    chatEndRef.current?.scrollIntoView({ behavior: 'smooth', block: 'nearest' })
  }, [turns])

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
    }
  }, [])

  useEffect(
    () => () => {
      if (timerRef.current) window.clearInterval(timerRef.current)
      if (capturedTimerRef.current) window.clearTimeout(capturedTimerRef.current)
      recorderRef.current?.stream.getTracks().forEach((track) => track.stop())
      void audioCtxRef.current?.close().catch(() => undefined)
    },
    [],
  )

  function askContext() {
    return { history, today: todayIso(), language: lang }
  }

  function showCaptured(typed: boolean) {
    if (capturedTimerRef.current) window.clearTimeout(capturedTimerRef.current)
    setCaptured({ key: Date.now(), typed })
    capturedTimerRef.current = window.setTimeout(() => setCaptured(null), CAPTURED_MS)
  }

  function markUndone(id: number) {
    setTurns((all) => all.map((t) => (t.response?.transactions.some((tx) => tx.id === id) ? { ...t, undoneIds: [...t.undoneIds, id] } : t)))
  }

  function updateTurn(id: number, patch: Partial<ChatTurn>) {
    setTurns((all) => all.map((t) => (t.id === id ? { ...t, ...patch } : t)))
  }

  async function undoFromToast(id: number) {
    try {
      await transactionsApi.remove(id)
      markUndone(id)
      toasts.show({ tone: 'success', title: ui.undone })
    } catch {
      toasts.show({ tone: 'error', title: ui.undoFailed, lines: [ui.undoFailedHelp] })
    }
  }

  /**
   * Libera a pessoa na hora: mostra o check, processa em segundo plano e avisa no fim
   * com o resumo (ou o erro, com "Tentar de novo").
   */
  async function submitAgent(call: () => Promise<AgentResponse>, typed?: string, turnId?: number) {
    setError(null)
    if (turnId === undefined) showCaptured(Boolean(typed))
    if (typed) setText('')
    const id = turnId ?? Date.now() + Math.random()
    if (turnId === undefined) setTurns((all) => [...all, { id, question: typed ?? null, status: 'pending', undoneIds: [] }])
    else updateTurn(id, { status: 'pending', retry: undefined, errorText: undefined })
    setPending((n) => n + 1)
    try {
      const response = await call()
      const question = typed ?? response.transcription ?? ''
      updateTurn(id, { question: question || null, status: 'done', response })
      if (response.status === 'ANSWERED' || response.status === 'INTERRUPTED') {
        setHistory((current) => nextHistory(current, question, response.answer))
      }
      if (!mountedRef.current) {
        const summary = summarizeAgentResponse(response, lang)
        const only = response.transactions.length === 1 ? response.transactions[0] : null
        toasts.show({ ...summary, action: only ? { label: ui.undo, run: () => undoFromToast(only.id) } : undefined })
      }
    } catch (e) {
      const limited = e instanceof ApiError && e.status === 429
      const paused = e instanceof ApiError && e.status === 503
      const limit = describeCapture(LIMIT_REACHED, lang)
      const errorText = paused
        ? ui.aiPaused
        : limited ? `${limit.title} ${limit.detail ?? ''}`.trim() : `${ui.answerFailed} ${ui.checkInternet}`
      updateTurn(id, {
        status: 'error',
        errorText,
        retry: limited || paused ? undefined : () => void submitAgent(call, typed, id),
      })
      if (!mountedRef.current) {
        toasts.show(
          paused
            ? { tone: 'warning', title: ui.aiPaused, lines: [] }
            : limited
              ? { tone: 'warning', title: limit.title, lines: limit.detail ? [limit.detail] : [] }
              : { tone: 'error', title: ui.answerFailed, lines: [typed ? ui.you(typed) : ui.checkInternet] },
        )
      }
    } finally {
      setPending((n) => n - 1)
    }
  }


  async function submit(call: () => Promise<CaptureResponse>, typed?: string) {
    setPhase('sending')
    setError(null)
    try {
      const response = await call()
      setResult({ response, sentence: typed ?? response.transcription ?? '' })
      if (typed && response.status === 'REGISTERED') setText('')
    } catch (e) {
      setResult(null)
      if (e instanceof ApiError && e.status === 429) setResult({ response: LIMIT_REACHED, sentence: '' })
      else if (e instanceof ApiError && e.status === 503) setError(failure(ui.aiPaused))
      else setError(failure(ui.sendFailed, ui.checkInternet))
    } finally {
      setPhase('idle')
    }
  }

  /** O AudioContext nasce no toque (antes de qualquer await): o Safari do iPhone exige um gesto. */
  function audioContext(): AudioContext | null {
    const Ctor = window.AudioContext ?? (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext
    if (!Ctor) return null
    try {
      if (!audioCtxRef.current || audioCtxRef.current.state === 'closed') audioCtxRef.current = new Ctor()
      void audioCtxRef.current.resume().catch(() => undefined)
      return audioCtxRef.current
    } catch {
      return null
    }
  }

  function listenTo(stream: MediaStream, ctx: AudioContext | null) {
    if (!ctx) return
    try {
      const analyser = ctx.createAnalyser()
      analyser.fftSize = 256
      analyser.smoothingTimeConstant = 0.6
      ctx.createMediaStreamSource(stream).connect(analyser)
      analyserRef.current = analyser
    } catch {
      analyserRef.current = null
    }
  }

  async function startRecording() {
    setError(null)
    if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined') {
      setError(failure(ui.noRecorder, ui.httpsOnly))
      return
    }
    const ctx = audioContext()
    let stream: MediaStream
    try {
      stream = await navigator.mediaDevices.getUserMedia({ audio: true })
    } catch {
      setError(failure(ui.micBlocked, ui.micBlockedHelp))
      return
    }
    const mimeType = pickRecordingMimeType((type) => MediaRecorder.isTypeSupported(type))
    const recorder = new MediaRecorder(stream, mimeType ? { mimeType } : undefined)
    const chunks: Blob[] = []
    recorder.ondataavailable = (event) => {
      if (event.data.size > 0) chunks.push(event.data)
    }
    recorder.onstop = () => {
      stream.getTracks().forEach((track) => track.stop())
      analyserRef.current?.disconnect()
      analyserRef.current = null
      if (timerRef.current) window.clearInterval(timerRef.current)
      const audio = new Blob(chunks, { type: recorder.mimeType || mimeType || 'audio/webm' })
      if (agentMode) setPhase('idle')
      if (audio.size === 0) {
        setPhase('idle')
        setError(failure(ui.nothingHeard, ui.nothingHeardHelp))
        return
      }
      if (agentMode) void submitAgent(() => agentApi.voice(audio, askContext()))
      else void submit(() => captureApi.voice(audio))
    }
    recorderRef.current = recorder
    listenTo(stream, ctx)
    recorder.start()
    if (capturedTimerRef.current) window.clearTimeout(capturedTimerRef.current)
    setCaptured(null)
    setResult(null)
    setElapsed(0)
    setPhase('recording')
    const startedAt = Date.now()
    timerRef.current = window.setInterval(() => {
      const seconds = (Date.now() - startedAt) / 1000
      setElapsed(seconds)
      if (seconds >= MAX_RECORDING_SECONDS) recorder.stop()
    }, 250)
  }

  function toggleRecording() {
    if (phase === 'recording') recorderRef.current?.stop()
    else if (phase === 'idle') void startRecording()
  }

  function sendText(event: FormEvent) {
    event.preventDefault()
    const sentence = text.trim()
    if (!sentence || phase !== 'idle') return
    if (agentMode) void submitAgent(() => agentApi.text(sentence, askContext()), sentence)
    else void submit(() => captureApi.text(sentence), sentence)
  }

  async function undo(id = result?.response.transaction?.id) {
    if (!id) return
    setBusy(true)
    try {
      await transactionsApi.remove(id)
      setResult((current) => (current ? { ...current, undone: true } : current))
      markUndone(id)
    } catch {
      setError(failure(ui.undoFailed, ui.undoFailedHelp))
    } finally {
      setBusy(false)
    }
  }

  async function openEdit(id = result?.response.transaction?.id) {
    if (!id) return
    setBusy(true)
    try {
      const today = todayIso()
      const found = (await transactionsApi.list({ startDate: today, endDate: today })).find((t) => t.id === id)
      if (found) setEditing(found)
      else setError(failure(ui.editMissing, ui.editMissingHelp))
    } catch {
      setError(failure(ui.editFailed))
    } finally {
      setBusy(false)
    }
  }

  async function createCategoryAndRegister() {
    const category = result?.response.category
    if (!category || !result?.sentence) return
    setBusy(true)
    try {
      await categoriesApi.create(category.name, category.type)
      await submit(() => captureApi.text(result.sentence), result.sentence)
    } catch {
      setError(failure(ui.createFailed(category.name)))
    } finally {
      setBusy(false)
    }
  }

  const orbMode: OrbMode =
    phase === 'recording' ? 'recording' : phase === 'sending' ? 'busy' : captured ? 'captured' : 'idle'

  const message = error ?? (!agentMode && result ? describeCapture(result.response, lang) : null)
  const registered = result?.response.status === 'REGISTERED' ? result.response.transaction : null

  return (
    <main className="flex min-h-0 flex-1 flex-col overflow-x-hidden overflow-y-auto bg-background">
      <header className="flex items-center justify-between px-5 pt-5">
        <span className="flex items-center gap-2.5">
          <LogoMark className="text-fg" />
          <span className="font-display text-lg font-semibold tracking-[-0.02em]">money flow</span>
        </span>
        {onboarding ? (
          <button
            type="button"
            onClick={onboarding.onSkip}
            className="border border-edge px-3 py-2 text-xs text-fg-muted transition-colors hover:text-fg"
          >
            {ui.skip}
          </button>
        ) : (
          <button
            type="button"
            onClick={onOpenDashboard}
            className="flex items-center gap-2 border border-edge px-3 py-2 text-xs text-fg-muted transition-colors hover:text-fg md:hidden"
          >
            <LayoutGrid className="size-4" strokeWidth={1.8} />
            {ui.dashboard}
          </button>
        )}
      </header>

      <section className="flex flex-1 flex-col items-center justify-center gap-7 px-5 py-8 text-center">
        <div className="flex flex-col items-center gap-2">
          <span className="eyebrow">{onboarding ? ui.lastStep : ui.agentEyebrow}</span>
          <h1 className="font-display text-4xl font-normal tracking-[-0.02em] text-fg">{agentMode ? ui.agentTitle : ui.title}</h1>
          <p className="max-w-xs text-[15px] text-fg-muted">
            {agentMode ? ui.agentSubtitle : ui.subtitle}
          </p>
        </div>

        <button
          type="button"
          onClick={toggleRecording}
          disabled={phase === 'sending' || busy}
          aria-label={phase === 'recording' ? ui.stop : ui.record}
          className="group relative flex size-56 items-center justify-center rounded-full outline-none transition-transform duration-150 focus-visible:ring-2 focus-visible:ring-brand/60 active:scale-95 disabled:opacity-60"
        >
          {/* O canvas passa das bordas do botão: os picos da voz não são cortados. */}
          <VoiceOrb
            mode={orbMode}
            analyserRef={analyserRef}
            className="pointer-events-none absolute -inset-1/2 size-[200%] max-w-none"
          />
          {phase === 'sending' && <Loader2 className="relative size-7 animate-spin text-brand" strokeWidth={1.8} />}
        </button>

        <div className="flex flex-col items-center gap-2" aria-live="polite">
          <p className={cn('font-mono text-xs', captured && phase === 'idle' ? 'text-data' : 'text-fg-subtle')}>
            {phase === 'recording'
              ? ui.recording(formatElapsed(elapsed))
              : phase === 'sending'
                ? ui.sending
                : captured
                  ? captured.typed ? ui.sent : ui.captured
                  : ui.tapToSpeak}
          </p>
          {pending > 0 && (
            <p className="flex items-center gap-1.5 font-mono text-[11px] text-fg-subtle">
              <Loader2 className="size-3 animate-spin" strokeWidth={2} />
              {ui.processing(pending)}
            </p>
          )}
        </div>

        {agentMode && turns.length > 0 && (
          <div role="log" aria-live="polite" className="flex w-full max-w-xl flex-col gap-4 text-left">
            {turns.map((turn) => (
              <div key={turn.id} className="flex flex-col gap-2">
                <div className="flex justify-end">
                  <div className="max-w-[85%] border border-brand/30 bg-brand/10 px-4 py-3 text-[15px] text-fg">
                    {turn.question ?? (
                      <span className="flex items-center gap-2 text-fg-muted">
                        <TypingDots /> {ui.transcribing}
                      </span>
                    )}
                  </div>
                </div>
                <div className="flex justify-start">
                  <div className="flex max-w-[85%] flex-col gap-2">
                    <span className="flex items-center gap-1.5 font-mono text-[11px] text-fg-subtle">
                      <LogoMark className="size-3.5 text-fg-subtle" /> Money Flow
                    </span>
                    {turn.status === 'pending' ? (
                      <div className="border border-edge bg-surface px-4 py-3">
                        <TypingDots />
                      </div>
                    ) : turn.status === 'error' ? (
                      <div className="border border-negative/50 bg-surface px-4 py-3 text-[15px] text-fg">
                        {turn.errorText}
                        {turn.retry && (
                          <button
                            type="button"
                            onClick={turn.retry}
                            className="mt-2 block text-sm font-medium text-brand underline-offset-2 hover:underline"
                          >
                            {ui.retry}
                          </button>
                        )}
                      </div>
                    ) : (
                      <>
                        <div className="border border-edge bg-surface px-4 py-3 text-[15px] text-fg">
                          {turn.response?.status === 'ANSWERED'
                            ? turn.response.answer
                            : turn.response?.status === 'INTERRUPTED'
                              ? ui.interrupted
                              : ui.notUnderstoodAgent}
                        </div>
                        {turn.response?.transactions.map((tx) => {
                          const undone = turn.undoneIds.includes(tx.id)
                          const card = describeAgentTransaction(tx, lang)
                          return (
                            <div key={tx.id} className={cn('border bg-surface p-4', undone ? 'border-edge' : 'border-data/50')}>
                              {undone ? (
                                <p className="text-sm text-fg">{ui.undone}</p>
                              ) : (
                                <>
                                  <p className="text-[15px] font-medium text-fg">{card.title}</p>
                                  {card.detail && <p className="mt-1 text-sm text-fg-muted">{card.detail}</p>}
                                  <div className="mt-4 flex gap-2">
                                    <button
                                      type="button"
                                      onClick={() => void undo(tx.id)}
                                      disabled={busy}
                                      className="flex flex-1 items-center justify-center gap-2 border border-edge px-3 py-2.5 text-sm text-fg transition-colors hover:border-negative/60 disabled:opacity-60"
                                    >
                                      <Undo2 className="size-4" strokeWidth={1.8} /> {ui.undo}
                                    </button>
                                    <button
                                      type="button"
                                      onClick={() => void openEdit(tx.id)}
                                      disabled={busy}
                                      className="flex flex-1 items-center justify-center gap-2 border border-edge px-3 py-2.5 text-sm text-fg transition-colors hover:border-brand/60 disabled:opacity-60"
                                    >
                                      <Pencil className="size-4" strokeWidth={1.8} /> {ui.edit}
                                    </button>
                                  </div>
                                </>
                              )}
                            </div>
                          )
                        })}
                      </>
                    )}
                  </div>
                </div>
              </div>
            ))}
            <div ref={chatEndRef} className="scroll-mb-28" />
          </div>
        )}

        {message && (
          <div
            role="status"
            className={cn(
              'w-full max-w-sm border bg-surface p-4 text-left',
              message.tone === 'success' && !result?.undone && 'border-data/50',
              message.tone === 'warning' && 'border-brand/40',
              message.tone === 'error' && 'border-negative/50',
              result?.undone && 'border-edge',
            )}
          >
            {result?.undone ? (
              <p className="text-sm text-fg">{ui.undone}</p>
            ) : (
              <>
                <p className="text-[15px] font-medium text-fg">{message.title}</p>
                {message.detail && <p className="mt-1 text-sm text-fg-muted">{message.detail}</p>}
                {registered && result?.response.transcription && (
                  <p className="mt-2 font-mono text-xs text-fg-subtle">{ui.heard(result.response.transcription)}</p>
                )}
              </>
            )}

            {registered && onboarding && (
              <button
                type="button"
                onClick={onboarding.onFinished}
                className="mt-4 w-full bg-brand px-3 py-2.5 text-sm font-medium text-background"
              >
                {ui.finish}
              </button>
            )}

            {registered && !result?.undone && (
              <div className="mt-4 flex gap-2">
                <button
                  type="button"
                  onClick={() => void undo()}
                  disabled={busy}
                  className="flex flex-1 items-center justify-center gap-2 border border-edge px-3 py-2.5 text-sm text-fg transition-colors hover:border-negative/60 disabled:opacity-60"
                >
                  <Undo2 className="size-4" strokeWidth={1.8} /> {ui.undo}
                </button>
                <button
                  type="button"
                  onClick={() => void openEdit()}
                  disabled={busy}
                  className="flex flex-1 items-center justify-center gap-2 border border-edge px-3 py-2.5 text-sm text-fg transition-colors hover:border-brand/60 disabled:opacity-60"
                >
                  <Pencil className="size-4" strokeWidth={1.8} /> {ui.edit}
                </button>
              </div>
            )}

            {result?.response.status === 'CATEGORY_NOT_FOUND' && !error && (
              <button
                type="button"
                onClick={createCategoryAndRegister}
                disabled={busy || phase !== 'idle'}
                className="mt-4 w-full bg-brand px-3 py-2.5 text-sm font-medium text-background disabled:opacity-60"
              >
                {ui.createAndRegister(result.response.category?.name ?? '')}
              </button>
            )}
          </div>
        )}
      </section>

      <form
        onSubmit={sendText}
        className="sticky bottom-0 flex gap-2 border-t border-edge bg-background px-4 pt-3 pb-[max(12px,env(safe-area-inset-bottom))]"
      >
        <input
          value={text}
          onChange={(event) => setText(event.target.value)}
          maxLength={agentMode ? 500 : 300}
          placeholder={agentMode ? ui.agentPlaceholder : ui.placeholder}
          aria-label={agentMode ? ui.agentTypeLabel : ui.typeLabel}
          className="min-w-0 flex-1 border border-edge bg-surface-raised px-3.5 py-3 text-base text-fg outline-none placeholder:text-fg-subtle focus:border-brand/60"
        />
        <button
          type="submit"
          disabled={!text.trim() || phase !== 'idle'}
          aria-label={ui.send}
          className="flex w-12 items-center justify-center bg-brand text-background disabled:opacity-40"
        >
          <SendHorizontal className="size-5" strokeWidth={1.8} />
        </button>
      </form>

      {editing && (
        <EditTransactionDialog
          transaction={editing}
          onClose={() => setEditing(null)}
          onSaved={() => {
            setEditing(null)
            setResult(null)
            setError(null)
          }}
        />
      )}
    </main>
  )
}

/** Três pontinhos de "digitando" enquanto o áudio vira texto ou a resposta não chega. */
function TypingDots() {
  return (
    <span aria-hidden className="inline-flex items-center gap-1">
      {[0, 1, 2].map((i) => (
        <span
          key={i}
          className="size-1.5 rounded-full bg-current animate-[typingDot_1.1s_ease-in-out_infinite]"
          style={{ animationDelay: `${i * 0.15}s` }}
        />
      ))}
    </span>
  )
}
