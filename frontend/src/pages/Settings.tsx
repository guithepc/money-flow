import { useState, type FormEvent } from 'react'
import { Download, Trash2, Languages } from 'lucide-react'
import { ApiError, authApi, onboardingApi, ownerApi } from '@/lib/api'
import { LanguageToggle } from '@/components/LanguageToggle'
import { useLanguage, type Lang } from '@/lib/i18n'
import { clearToken } from '@/lib/auth'
import { LANDING_URL, LEGAL_PATHS } from '@/lib/legal'

const outlineButton =
  'flex w-fit items-center gap-2.5 border border-edge px-5 py-3 text-sm font-semibold uppercase tracking-[0.04em] text-fg-muted transition-colors duration-150 hover:border-fg-subtle hover:text-fg disabled:opacity-50'

const fieldClass =
  'w-full border border-edge bg-surface-raised px-3.5 py-3 text-sm text-fg outline-none transition-colors duration-150 placeholder:text-fg-subtle focus:border-negative/60'

/** Baixa um objeto como arquivo .json. */
function downloadJson(data: unknown, fileName: string) {
  const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  link.click()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

export function Settings() {
  const { lang, setLang } = useLanguage()
  const [savingLanguage, setSavingLanguage] = useState(false)
  const [languageError, setLanguageError] = useState<string | null>(null)

  async function changeLanguage(next: Lang) {
    if (next === lang) return
    setSavingLanguage(true)
    setLanguageError(null)
    try {
      await onboardingApi.changeLanguage(next)
      setLang(next)
    } catch {
      setLanguageError(lang === 'pt' ? 'Não consegui trocar o idioma.' : "Couldn't change the language.")
    } finally {
      setSavingLanguage(false)
    }
  }
  const [exporting, setExporting] = useState(false)
  const [exportError, setExportError] = useState<string | null>(null)

  const [confirmingDelete, setConfirmingDelete] = useState(false)
  const [deletePassword, setDeletePassword] = useState('')
  const [deleting, setDeleting] = useState(false)
  const [deleteError, setDeleteError] = useState<string | null>(null)

  async function handleExport() {
    setExporting(true)
    setExportError(null)
    try {
      const data = await ownerApi.exportData()
      downloadJson(data, `money-flow-dados-${new Date().toISOString().slice(0, 10)}.json`)
    } catch {
      setExportError('Não foi possível exportar seus dados. Tente novamente.')
    } finally {
      setExporting(false)
    }
  }

  async function handleDelete(e: FormEvent) {
    e.preventDefault()
    setDeleting(true)
    setDeleteError(null)
    try {
      await ownerApi.deleteAccount(deletePassword)
      // Conta apagada (as sessões foram junto, em cascata). A resposta já limpa o cookie de refresh;
      // o logout garante isso também em dev cross-origin, onde aquele Set-Cookie é ignorado.
      await authApi.logout().catch(() => {})
      clearToken()
      window.location.assign(LANDING_URL)
    } catch (err) {
      setDeleteError(
        err instanceof ApiError && err.status === 403
          ? 'Senha incorreta.'
          : 'Não foi possível excluir a conta. Tente novamente.',
      )
      setDeleting(false)
    }
  }

  function cancelDelete() {
    setConfirmingDelete(false)
    setDeletePassword('')
    setDeleteError(null)
  }

  return (
    <main className="bg-page-grid flex-1 overflow-y-auto px-10 pt-9 pb-10">
      <header className="mb-7 flex flex-col gap-2.5">
        <span className="eyebrow">Preferências</span>
        <h1 className="font-display text-5xl leading-[52px] font-normal tracking-[-0.02em] text-fg">
          Configurações
        </h1>
        <p className="text-[15px] text-fg-muted">Idioma, seus dados e sua conta.</p>
      </header>

      <div className="flex max-w-xl flex-col gap-6">
        <section className="flex flex-col gap-4 border border-edge bg-surface p-6">
          <div className="flex items-start gap-4">
            <span className="flex size-10 shrink-0 items-center justify-center border border-edge">
              <Languages className="size-5 text-fg-muted" strokeWidth={1.8} />
            </span>
            <div className="flex flex-col gap-1">
              <h2 className="font-display text-2xl font-normal tracking-[-0.02em] text-fg">Idioma · Language</h2>
              <p className="text-sm text-fg-muted">
                {lang === 'pt' ? 'Tela de gravar, menu e onboarding.' : 'Record screen, menu and onboarding.'}
              </p>
            </div>
          </div>
          <LanguageToggle value={lang} onChange={changeLanguage} disabled={savingLanguage} />
          {languageError && <p className="text-sm text-negative">{languageError}</p>}
        </section>

        <section className="flex flex-col gap-6 border border-edge bg-surface p-6">
          <div className="flex items-start gap-4">
            <span className="flex size-10 shrink-0 items-center justify-center border border-edge">
              <Download className="size-5 text-fg-muted" strokeWidth={1.8} />
            </span>
            <div className="flex flex-col gap-1">
              <h2 className="font-display text-2xl font-normal tracking-[-0.02em] text-fg">Seus dados</h2>
              <p className="text-sm text-fg-muted">
                Baixe uma cópia de tudo que o Money Flow guarda sobre você: perfil, contas, categorias e
                transações, em JSON.
              </p>
            </div>
          </div>

          <button type="button" onClick={handleExport} disabled={exporting} className={outlineButton}>
            {exporting ? 'Exportando…' : 'Exportar meus dados'}
            <Download className="size-4" strokeWidth={2.2} />
          </button>

          {exportError && (
            <div className="border border-negative/40 bg-negative/10 px-4 py-3 text-sm text-negative">
              {exportError}
            </div>
          )}

          <p className="flex flex-wrap gap-x-5 gap-y-2 font-mono text-xs text-fg-subtle">
            <a href={LEGAL_PATHS.terms} target="_blank" rel="noopener noreferrer" className="hover:text-fg">
              Termos de uso
            </a>
            <a href={LEGAL_PATHS.privacy} target="_blank" rel="noopener noreferrer" className="hover:text-fg">
              Política de privacidade
            </a>
          </p>
        </section>

        <section className="flex flex-col gap-6 border border-negative/40 bg-surface p-6">
          <div className="flex items-start gap-4">
            <span className="flex size-10 shrink-0 items-center justify-center border border-negative/40">
              <Trash2 className="size-5 text-negative" strokeWidth={1.8} />
            </span>
            <div className="flex flex-col gap-1">
              <span className="label-mono text-[11px] text-negative">Zona de perigo</span>
              <h2 className="font-display text-2xl font-normal tracking-[-0.02em] text-fg">Excluir conta</h2>
              <p className="text-sm text-fg-muted">
                Apaga sua conta e todos os seus dados (contas, categorias e transações) de forma permanente. Essa
                ação não pode ser desfeita.
              </p>
            </div>
          </div>

          {!confirmingDelete ? (
            <button
              type="button"
              onClick={() => setConfirmingDelete(true)}
              className="flex w-fit items-center gap-2.5 border border-negative/50 px-5 py-3 text-sm font-semibold uppercase tracking-[0.04em] text-negative transition-colors duration-150 hover:bg-negative/10"
            >
              Excluir conta
              <Trash2 className="size-4" strokeWidth={2.2} />
            </button>
          ) : (
            <form onSubmit={handleDelete} className="flex flex-col gap-4">
              <label className="flex flex-col gap-2">
                <span className="label-mono text-[11px] text-fg-muted">Confirme com sua senha atual</span>
                <input
                  type="password"
                  required
                  autoFocus
                  autoComplete="current-password"
                  value={deletePassword}
                  onChange={(e) => setDeletePassword(e.target.value)}
                  className={fieldClass}
                  placeholder="••••••••"
                />
              </label>

              {deleteError && (
                <div className="border border-negative/40 bg-negative/10 px-4 py-3 text-sm text-negative">
                  {deleteError}
                </div>
              )}

              <div className="flex flex-wrap gap-3">
                <button
                  type="submit"
                  disabled={deleting || deletePassword.length === 0}
                  className="flex items-center gap-2.5 bg-negative px-5 py-3 text-sm font-semibold uppercase tracking-[0.04em] text-black transition-opacity duration-150 hover:opacity-90 disabled:opacity-50"
                >
                  {deleting ? 'Excluindo…' : 'Excluir definitivamente'}
                </button>
                <button type="button" onClick={cancelDelete} disabled={deleting} className={outlineButton}>
                  Cancelar
                </button>
              </div>
            </form>
          )}
        </section>
      </div>
    </main>
  )
}
