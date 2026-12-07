import type { CaptureTone } from './capture'

/** Ação dentro do aviso, como "Desfazer". */
export interface ToastAction {
  label: string
  run: () => Promise<void> | void
}

export interface Toast {
  id: number
  tone: CaptureTone
  title: string
  /** Uma linha por item (ex.: cada gasto registrado). */
  lines?: string[]
  action?: ToastAction
}

type Listener = (toasts: Toast[]) => void

/** Quanto tempo cada aviso fica na tela. Erro fica mais, para dar tempo de ler. */
export const TOAST_MS: Record<CaptureTone, number> = { success: 6000, warning: 8000, error: 10000 }

/**
 * Avisos que sobrevivem à troca de tela: o áudio é processado em segundo plano e o
 * resultado pode chegar quando a pessoa já está no painel.
 */
export function createToastStore(schedule: (fn: () => void, ms: number) => unknown = (fn, ms) => setTimeout(fn, ms)) {
  let toasts: Toast[] = []
  let nextId = 1
  const listeners = new Set<Listener>()
  const emit = () => listeners.forEach((listener) => listener(toasts))

  function dismiss(id: number) {
    const before = toasts.length
    toasts = toasts.filter((t) => t.id !== id)
    if (toasts.length !== before) emit()
  }

  function show(toast: Omit<Toast, 'id'>): number {
    const id = nextId++
    // No máximo três de uma vez: o mais antigo sai.
    toasts = [...toasts, { ...toast, id }].slice(-3)
    emit()
    schedule(() => dismiss(id), TOAST_MS[toast.tone])
    return id
  }

  function subscribe(listener: Listener): () => void {
    listeners.add(listener)
    listener(toasts)
    return () => {
      listeners.delete(listener)
    }
  }

  return { show, dismiss, subscribe }
}

export const toasts = createToastStore()
