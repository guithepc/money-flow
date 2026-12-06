# Money Flow

Personal finance tracker where you **say** what you spent: "gastei 25 no supermercado" becomes an expense in Mercado on the account you use most. The main interface is a PWA (the web app saved to the iPhone home screen from Safari) with a record button; the React dashboard shows balances and analytics.

Built as a real tool I use daily to manage finances across currencies (EUR/BRL), now multi-user: anyone can register and set up their accounts in under a minute.

![Dashboard](docs/dashboard.png)

## Architecture

```
                    ┌──────────────────────┐
                    │     Traefik          │
                    │  (reverse proxy)     │
                    │  TLS + WAF + Rate    │
                    └─────┬──────┬─────────┘
                          │      │
              /api/*      │      │     /*
                          │      │
                 ┌────────▼──┐ ┌─▼──────────┐
                 │  Spring   │ │   React    │
                 │  Boot API │ │  Dashboard │
                 │  (8080)   │ │  (nginx)   │
                 └──┬─────┬──┘ └────────────┘
                    │     │
          ┌─────────▼─┐ ┌─▼──────────────┐
          │ PostgreSQL│ │ OpenAI         │
          │ 17+Flyway │ │ Whisper + GPT  │
          └───────────┘ └────────────────┘
```

## Tech Stack

### Backend
- Java 25 + Spring Boot 4
- Spring Security with JWT (stateless sessions), every read and write scoped by the authenticated owner
- Spring Data JPA (Hibernate) with `ddl-auto=validate`, schema managed by Flyway migrations
- PostgreSQL 17 with custom ENUMs (`frequency`, `operation`, `category_type`, `currency`) and `NUMERIC` for monetary values
- OpenAI Java SDK: Whisper for voice transcription, GPT for parsing the transcription into a transaction
- Mailroomly REST API for transactional email (password reset), called with Spring's `RestClient`

### Frontend
- React 19 + TypeScript + Vite
- Tailwind CSS 4 with the "Tinta" palette (dark, lime accent) and Space Grotesk / Plus Jakarta Sans / Space Mono
- Recharts for balance history, income vs expense and category donut
- lucide-react icons

### Infrastructure
- Docker with multi-stage builds for both backend (Temurin JDK/JRE) and frontend (Node + nginx)
- Docker Compose orchestrating backend, frontend and PostgreSQL (internal network, DB not exposed)
- Traefik v3 as reverse proxy with automatic Let's Encrypt TLS, Coraza WAF (OWASP CRS), rate limiting and security headers
- Self-hosted on VPS

## Database Schema

Five domain tables with PostgreSQL ENUMs for fixed domains and foreign keys for user-created entities:

| Table | Purpose |
|-------|---------|
| `owner` | User accounts with email/password auth, `language` and onboarding state (`onboarding_step`) |
| `account` | Financial accounts (checking, savings, etc.) with running balance and currency (`BRL`/`EUR`/`USD`) |
| `category` | Transaction categories, per user, typed `EXPENSE`/`INCOME`, unique per `(owner_id, description)` |
| `recurring_payment` | Templates for recurring charges, amount can change over time |
| `transactions` | Immutable financial event records |

Support tables: `refresh_token` (hashed, rotated browser sessions), `voice_usage` (daily voice and text caps per owner) and `owner_sequence` (per-owner numbering).
`account` and `transactions` carry a `display_number` (1, 2, 3... per owner) filled by a trigger; the primary key stays internal.

Key design decisions:
- `NUMERIC` for all monetary values, `BigDecimal` in Java. Never floating point for money
- Currency lives on the account. There are no exchange rates: amounts in different currencies are never summed together
- `recurring_payment` and `transactions` both have `amount`. Not duplication. The template can change (e.g. gym price increases), the recorded event doesn't
- `recurring_payment_id` in transactions is nullable. Ad-hoc transactions from the PWA don't come from recurring rules
- Schema is version-controlled in `backend/src/main/resources/db/migration` (Flyway) and validated by Hibernate at startup. Existing databases adopt `V1__baseline.sql` through `baseline-on-migrate`

| Migration | Change |
|-----------|--------|
| `V1__baseline.sql` | Original schema (owner, account, category, recurring_payment, transactions) |
| `V2__category_per_owner.sql` | `category.owner_id` + `category.type`, merges duplicated descriptions |
| `V3__account_currency.sql` | `currency` enum and `account.currency` (default `EUR`) |
| `V4__owner_invite_columns.sql` | One-time Telegram invite (`invite_uuid`, `invite_expiration`) |
| `V5__telegram_processed_update.sql` | Processed `update_id`s for webhook idempotency |
| `V6__owner_onboarding.sql` | Bot language and onboarding state (`onboarding_step`, `onboarding_draft`) |
| `V7__password_reset.sql` | Password reset tokens and `password_changed_at` |
| `V8__refresh_token.sql` | Persistent browser sessions (hashed, rotated refresh tokens) |
| `V9__voice_usage.sql` | Daily voice-message counter per owner |
| `V10__terms_acceptance.sql` | Accepted terms version and date |
| `V11__owner_created_at.sql` | `owner.created_at` for the admin metrics |
| `V12__text_usage.sql` | Daily typed-message counter (`voice_usage.text_count`) |
| `V13__owner_display_number.sql` | Per-owner `display_number` on accounts and transactions (trigger + `owner_sequence`) |
| `V14__transaction_created_at.sql` | `transactions.created_at` for the activation funnel |
| `V15__onboarding_without_bot_steps.sql` | Owners midway in the bot's account steps resume at the PWA's accounts step. The bot's columns and tables stay (unmapped) until a later migration drops them |

## Voice and text capture

Say or type a sentence like *"gastei 25 no supermercado"* on the PWA's record screen. Audio is transcribed by Whisper and the text is parsed by GPT (`prompts/voice-parser.txt`) against **your** categories and accounts, then registered as an expense or income (`TransactionCaptureService`).

- **Category by meaning:** "supermercado" lands in Mercado, "estacionamento" in Transporte, "farmácia" in Saúde when you have it. Only when nothing in your list covers the subject does the PWA offer to create one.
- **Account optional:** without an account in the sentence, the one with the most transactions in the last 90 days is used.
- **Amounts are never guessed:** a missing, zero or ambiguous amount gets "não entendi" instead of a wrong value.
- **Daily caps:** 20 voice notes (`voice.daily-limit`) and 100 texts (`text.daily-limit`) per owner, counted before OpenAI is called.
- Parser quality is measured with `backend/eval/voice-parser` (100 sentences against the real API; see its README).

## Dashboard

Web interface for financial analytics (pt-BR):

- Split-screen login and register
- **Dashboard**
  - Accumulated balance with account switcher (all accounts or one)
  - Balance history line chart for the selected period
  - KPI strip: income, expenses and period balance
  - Spending by category (donut + ranked list)
  - Monthly income vs expense comparison
  - Recent transactions grouped by day
  - Period picker (week, 30 days, month, year or custom range), currency display selector (BRL / EUR / USD) and a toggle to hide values
- **Onboarding** (first access, also right after sign-up): language (🇧🇷/🇬🇧, preselected from the browser) → accounts with current balance → the base categories in that language → first expense on the capture screen. State in `owner.onboarding_step`, so it resumes where the person stopped
- **Registrar** (`/registrar`, the PWA `start_url`): tap the microphone, say the expense, see it registered with **Desfazer** and **Editar**; or type the sentence. Full screen on the phone
- **Contas**: total balance and list of accounts (new account, rename, delete)
- **Configurações**: language, data export, account deletion
- **Admin** (only for `app.admin-owner-ids`): activation funnel by signup week, users, transactions and accounts volumetry
- Installable PWA: `manifest.webmanifest`, `apple-touch-icon`, standalone display

## API Endpoints

All endpoints except `/api/auth/*` require `Authorization: Bearer <jwt>`. The owner always comes from the token, never from the request.

### Auth
Sessions use a short-lived access JWT (`JWT_EXPIRATION`, 15 min by default) kept only in memory by the dashboard, plus a 30-day refresh token (`JWT_REFRESH_EXPIRATION_DAYS`) in an `HttpOnly; Secure; SameSite=Strict` cookie scoped to `/api/auth`. The refresh token is opaque, stored hashed in `refresh_token` and rotated on every refresh; presenting an already-rotated token revokes the whole session. Set `AUTH_COOKIE_SECURE=false` only for local dev over plain http. Setting `owner.password_changed_at` rejects access tokens issued before it.

Password reset goes by email through [Mailroomly](https://mailroomly.com/docs/developers/rest). The link (`/reset-password?token=…`) is valid for 30 minutes and single-use; only the token's SHA-256 is stored in `password_reset_token`, and a new request replaces the previous link. Requests are limited to 3 per email per hour and always answer the same, whether or not the account exists. A successful reset ends every session and emails a "password changed" notice after commit. Configure `MAILROOMLY_API_KEY` (`mp_live_…` in production, `mp_test_…` in dev/staging: validated but never delivered) and `MAILROOMLY_FROM` (an address on a domain verified in Mailroomly). Without the key, nothing is sent and a warning is logged. `APP_FRONTEND_URL` sets the link's host in prod.

| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/api/auth/register` | Create a user, receive an access JWT and the refresh cookie |
| POST | `/api/auth/login` | Authenticate, receive an access JWT and the refresh cookie |
| POST | `/api/auth/refresh` | Exchange the refresh cookie for a new access JWT and rotate the cookie (`401` when missing, expired or revoked) |
| POST | `/api/auth/logout` | Revoke the session server-side and clear the cookie |
| POST | `/api/auth/password-reset/request` | Email a reset link (`{email}`); always `202`, `429` past the limit |
| POST | `/api/auth/password-reset/confirm` | Set a new password (`{token, newPassword}`); `204`, or `400` with `TOKEN_INVALID`, `TOKEN_EXPIRED`, `TOKEN_USED` or `WEAK_PASSWORD` |

### Owner
| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/api/owner/me` | Profile: terms status, admin flag |
| POST | `/api/owner/terms-acceptance` | Accept the current terms version |
| GET | `/api/owner/export` | Download all your data as JSON |
| DELETE | `/api/owner` | Delete the account and all its data (password required) |

### Accounts
| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/api/accounts` | List your accounts (with currency) |
| POST | `/api/accounts` | Create an account (`description`, `balance`, `currency`) |
| PUT | `/api/accounts/{id}` | Rename (`409` if the name is taken) |
| DELETE | `/api/accounts/{id}` | Delete the account with its transactions and recurring payments |

### Onboarding (PWA)
| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/api/onboarding` | `step` (`LANGUAGE`, `ACCOUNTS`, `FIRST_TRANSACTION`, `DONE`), language, account count, categories |
| POST | `/api/onboarding/language` | Choose `pt`/`en`: seeds the base categories in it (if none yet) and moves to accounts |
| POST | `/api/onboarding/accounts-done` | Moves to the first transaction (`409` without an account) |
| POST | `/api/onboarding/finish` | Skips the first transaction (`409` without an account) |
| PUT | `/api/onboarding/language` | Settings: change the language only |

### Categories
| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/api/categories` | List your categories |
| POST | `/api/categories` | Create one (`description`, `type`): `201` created, `200` already exists, `409` name taken by the other type |

### Transactions
Every query takes `startDate` / `endDate` and an optional `accountId`.

| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/api/transactions` | List transactions by date range |
| GET | `/api/transactions/total-spent-by-category` | Total spent in a category |
| GET | `/api/transactions/total-spent-by-time` | Total expenses in period |
| GET | `/api/transactions/total-income-by-time` | Total income in period |
| GET | `/api/transactions/total-recurring-by-time` | Total recurring in period |
| GET | `/api/transactions/total-spent-ranked-by-category` | Spending ranked by category |
| GET | `/api/transactions/income-expense-monthly` | Monthly income vs expense |
| GET | `/api/transactions/history-balance` | Daily balance history |
| PUT | `/api/transactions/{id}` | Edit description, category and amount (balance adjusted by the difference) |
| DELETE | `/api/transactions/{id}` | Delete (balance reverted); also the PWA's undo |

### Capture (PWA)
A typed sentence or a recorded voice note becomes a transaction, within the daily limits
(20 voice notes and 100 texts a day). The response carries only facts (`status`, the registered transaction with its
`id` for undo, or the category to offer creating); the PWA owns the wording.

| Method | Endpoint | Description |
|--------|----------|-------------|
| POST | `/api/capture/text` | `{"text": "gastei 25 no supermercado"}` (up to 300 characters) |
| POST | `/api/capture/voice` | Multipart `audio` up to 5MB: `audio/mp4` (Safari on iPhone), `audio/webm` (Chrome), ogg, mp3, wav |

`status` is `REGISTERED`, `NOT_UNDERSTOOD`, `CATEGORY_NOT_FOUND`, `CATEGORY_TYPE_MISMATCH`, `NO_ACCOUNT` or `LIMIT_REACHED` (HTTP 429).
Undo is `DELETE /api/transactions/{id}`.

### Admin
| Method | Endpoint | Description |
|--------|----------|-------------|
| GET | `/api/admin/metrics` | Users, transactions and accounts volumetry (`403` unless the owner is in `app.admin-owner-ids`) |
| GET | `/api/admin/funnel` | Activation funnel per signup week: signed up → finished onboarding → first transaction → returned the next week |

## Testar o PWA no iPhone (local)

Antes de qualquer deploy, a mudança é validada no Mac:

```bash
scripts/dev-pwa.sh
```

O script cria um banco separado (`money_flow_pwa`), sobe backend e frontend, cria um usuário de demonstração com
contas e categorias e abre um túnel HTTPS (ngrok), porque o iPhone só libera o microfone em HTTPS. Ele imprime o link e
o login. No iPhone: Safari → link → "Visit Site" → entrar → tocar no microfone. Para o ícone: Compartilhar → Adicionar
à Tela de Início. Ctrl+C derruba tudo.

Precisa de Postgres local rodando, `npm ci` em `frontend/`, ngrok autenticado e `OPENAI_API_KEY` no `.env`.
`scripts/verify/capture-e2e.sh` repete o fluxo inteiro num Chrome sem janela com microfone simulado.

## Backups

Backups are **encrypted** with [age](https://age-encryption.org): `ops/backup-db.sh` pipes `pg_dump` straight into `age`, and only the public key lives on the VPS, so whoever has the server can create backups but not read them.

- Daily at 03:30 UTC via a systemd timer (the VPS has no cron), kept for 14 days: `/root/backups/money-flow-<UTC>-daily.sql.age`.
- Before a deploy: `/opt/money-flow/ops/backup-db.sh pre-deploy` (labelled backups are not rotated).
- Setup, restore and key rotation: [docs/backups.md](docs/backups.md).

## Roadmap

Planned and tracked in Linear (project "Money Flow", team PCT). Current focus: the PWA voice capture on the iPhone
and transfers between accounts.
