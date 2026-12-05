import { AuthShell, authLink } from '@/components/AuthShell'
import { SUPPORT_EMAIL } from '@/lib/support'

interface ForgotPasswordProps {
  onBackToLogin: () => void
}

/** Sem envio de email ainda: a recuperação de senha é feita pelo suporte. */
export function ForgotPassword({ onBackToLogin }: ForgotPasswordProps) {
  const mailto = `mailto:${SUPPORT_EMAIL}?subject=${encodeURIComponent('Money Flow: recuperar senha')}`

  return (
    <AuthShell
      eyebrow="Money Flow"
      title="Esqueci a senha"
      subtitle="A recuperação de senha é feita pelo suporte."
    >
      <div className="flex flex-col gap-4">
        <p className="text-sm text-ink/80">
          Mande um email para{' '}
          <a href={mailto} className={authLink}>
            {SUPPORT_EMAIL}
          </a>{' '}
          a partir do email da sua conta. A gente confirma que é você e te ajuda a criar uma senha
          nova.
        </p>

        <p className="text-sm text-ink/65">
          Lembrou a senha?{' '}
          <button type="button" onClick={onBackToLogin} className={authLink}>
            Voltar para o login
          </button>
        </p>
      </div>
    </AuthShell>
  )
}
