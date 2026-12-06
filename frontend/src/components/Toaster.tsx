import { useEffect, useState } from 'react'
import { CircleAlert, CircleCheck, TriangleAlert, X } from 'lucide-react'
import { useLanguage } from '@/lib/i18n'
import { toasts as store, type Toast } from '@/lib/toast'
import { cn } from '@/lib/utils'

const ICONS = { success: CircleCheck, warning: TriangleAlert, error: CircleAlert } as const

/** Avisos no topo da tela (resultado do áudio processado em segundo plano). */
export function Toaster() {
  const [items, setItems] = useState<Toast[]>([])
  const [running, setRunning] = useState<number | null>(null)
  const { lang } = useLanguage()

  useEffect(() => store.subscribe(setItems), [])

  async function run(toast: Toast) {
    if (!toast.action) return
    setRunning(toast.id)
    try {
      await toast.action.run()
      store.dismiss(toast.id)
    } finally {
      setRunning(null)
    }
  }

  if (items.length === 0) return null
  return (
    <div className="pointer-events-none fixed inset-x-0 top-0 z-50 flex flex-col items-center gap-2 px-4 pt-[max(12px,env(safe-area-inset-top))]">
      {items.map((toast) => {
        const Icon = ICONS[toast.tone]
        return (
          <div
            key={toast.id}
            role={toast.tone === 'error' ? 'alert' : 'status'}
            className={cn(
              'pointer-events-auto animate-[fadeInUp_300ms_ease] flex w-full max-w-sm items-start gap-3 border bg-surface-raised p-3.5 text-left shadow-lg shadow-black/40',
              toast.tone === 'success' && 'border-data/50',
              toast.tone === 'warning' && 'border-brand/40',
              toast.tone === 'error' && 'border-negative/50',
            )}
          >
            <Icon
              className={cn(
                'mt-0.5 size-5 shrink-0',
                toast.tone === 'success' && 'text-data',
                toast.tone === 'warning' && 'text-brand',
                toast.tone === 'error' && 'text-negative',
              )}
              strokeWidth={1.8}
            />
            <div className="min-w-0 flex-1">
              <p className="text-sm font-medium text-fg">{toast.title}</p>
              {toast.lines?.map((line, i) => (
                <p key={i} className="mt-0.5 text-sm text-fg-muted">
                  {line}
                </p>
              ))}
              {toast.action && (
                <button
                  type="button"
                  onClick={() => void run(toast)}
                  disabled={running === toast.id}
                  className="mt-2 text-xs font-medium text-brand underline-offset-2 hover:underline disabled:opacity-60"
                >
                  {toast.action.label}
                </button>
              )}
            </div>
            <button
              type="button"
              onClick={() => store.dismiss(toast.id)}
              aria-label={lang === 'en' ? 'Dismiss' : 'Fechar'}
              className="-m-1 p-1 text-fg-subtle transition-colors hover:text-fg"
            >
              <X className="size-4" strokeWidth={1.8} />
            </button>
          </div>
        )
      })}
    </div>
  )
}
