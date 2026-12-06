import { useState, type FormEvent } from 'react'
import {
  AuthError,
  AuthNotice,
  AuthShell,
  AuthSubmit,
  authInput,
  authLabel,
  authLink,
} from '@/components/AuthShell'
import { ApiError, authApi } from '@/lib/api'
import { SUPPORT_EMAIL } from '@/lib/support'

interface ForgotPasswordProps {
  onBackToLogin: () => void
}

/** Pede o link de redefinição, enviado para o email da conta. */
export function ForgotPassword({ onBackToLogin }: ForgotPasswordProps) {
  const [email, setEmail] = useState('')
  const [loading, setLoading] = useState(false)
  const [sent, setSent] = useState(false)
  const [error, setError] = useState<string | null>(null)

  async function handleSubmit(e: FormEvent) {
    e.preventDefault()
    setLoading(true)
    setError(null)
    setSent(false)
    try {
      await authApi.requestPasswordReset(email)
      // O backend responde igual exista ou não a conta, então a mensagem também é sempre a mesma.
      setSent(true)
    } catch (err) {
      setError(
        err instanceof ApiError && err.status === 429
          ? 'Muitas tentativas. Tente de novo em uma hora.'
          : 'Não foi possível enviar agora. Tente de novo em instantes.',
      )
    } finally {
      setLoading(false)
    }
  }

  return (
    <AuthShell
      eyebrow="Money Flow"
      title="Esqueci a senha"
      subtitle="Enviamos um link de redefinição para o seu email."
    >
      <form onSubmit={handleSubmit} className="flex flex-col gap-4">
        {error && <AuthError message={error} />}
        {sent && (
          <AuthNotice>
            Se existir uma conta com esse email, enviamos o link de redefinição. Ele vale por 30
            minutos. Não chegou? Olhe a caixa de spam.
          </AuthNotice>
        )}

        <label className="flex flex-col gap-2">
          <span className={authLabel}>Email</span>
          <input
            type="email"
            required
            autoComplete="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            className={authInput}
            placeholder="voce@email.com"
          />
        </label>

        <AuthSubmit disabled={loading}>{loading ? 'Enviando…' : 'Enviar link'}</AuthSubmit>

        {/* Plano B para quem não tem mais acesso ao email da conta. */}
        <p className="text-sm text-ink/65">
          Não tem mais acesso a esse email? Fale com o suporte em{' '}
          <a href={`mailto:${SUPPORT_EMAIL}`} className={authLink}>
            {SUPPORT_EMAIL}
          </a>
        </p>

        <p className="text-sm text-ink/65">
          Lembrou a senha?{' '}
          <button type="button" onClick={onBackToLogin} className={authLink}>
            Voltar para o login
          </button>
        </p>
      </form>
    </AuthShell>
  )
}
