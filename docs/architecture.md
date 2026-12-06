# Money Flow architecture

Money Flow is a personal finance app you **talk to**. "gastei 25 no supermercado" becomes an expense in the right
category, "quanto gastei com mercado esse mês?" gets an answer computed from your own data, a screenshot of an exchange
receipt becomes a Bitcoin purchase, and a bank statement (CSV, OFX, PDF or a photo) becomes a month of categorized
transactions that the app learns from. It runs in production for real users as a PWA saved to the iPhone home screen.

This document describes the system as of **2026-12-06**: what is on `main` plus the stack of open pull requests that
turns the app into an agentic product. Every part that is not on `main` yet names its PR.

| | |
|---|---|
| **Channels** | One: the PWA (React + Vite). The Telegram bot was removed in #62 |
| **AI** | OpenAI only: transcription, a sentence parser, a tool-calling agent (Responses API) and vision for receipts and statements |
| **Parser quality** | 93% to 100% on four sets of real-world sentences, measured against the live API ([eval](../backend/eval/voice-parser/README.md)) |
| **Agent tools** | 7 tools, 2 of them write; the owner always comes from the JWT, never from the model |
| **Cost control** | 20 voice notes and 100 texts per owner per day, counted **before** any paid call |
| **Data** | Postgres 17, 17 Flyway migrations, `NUMERIC` for money, no amounts in logs, encrypted backups |
| **Runs on** | One VPS, Docker Compose behind Traefik (TLS, Coraza WAF, rate limit) |

Contents

1. [System context](#1-system-context)
2. [Containers and deployment](#2-containers-and-deployment)
3. [Backend components](#3-backend-components)
4. [Flows](#4-flows): session, capture, agent, statement import, Bitcoin receipt, password reset
5. [Data model](#5-data-model)
6. [Where AI is used](#6-where-ai-is-used)
7. [Security model](#7-security-model)
8. [Delivery: CI, local check, deploy, open PRs](#8-delivery)
9. [Decisions and why](#9-decisions-and-why)

Improvement points and the risk map: [docs/improvements.md](improvements.md). Architecture decision records:
[docs/adr/](adr/).

---

## 1. System context

```mermaid
flowchart LR
    user(["Owner<br/>iPhone or desktop browser"])
    admin(["Admin<br/>app.admin-owner-ids"])

    subgraph mf["Money Flow (self-hosted VPS)"]
        pwa["PWA<br/>React 19 + Vite"]
        api["API<br/>Spring Boot 4, Java 25"]
        db[("PostgreSQL 17")]
    end

    openai["OpenAI<br/>transcription, gpt-4o-mini,<br/>Responses API, vision"]
    mail["Mailroomly<br/>transactional email (#66)"]
    quotes["Binance ticker<br/>CoinGecko fallback (#64)"]
    bcb["Banco Central<br/>PTAX EUR/BRL (#64)"]

    user -- "voice, text, uploads" --> pwa
    admin --> pwa
    pwa -- "HTTPS /api, JWT" --> api
    api --> db
    api -- "audio, sentences, images, PDFs" --> openai
    api -- "reset links" --> mail
    api -- "BTC price" --> quotes
    api -- "exchange rate" --> bcb
```

There is one way in for people (the PWA) and four outbound dependencies. OpenAI is the only one that receives
financial content; section 6 lists exactly what it gets.

## 2. Containers and deployment

```mermaid
flowchart TB
    internet(("Internet"))

    subgraph vps["VPS, /opt/money-flow"]
        traefik["Traefik v3<br/>Let's Encrypt TLS<br/>Coraza WAF (OWASP CRS) on /api<br/>rate limit, security headers"]

        subgraph proxy["network traefik_proxy"]
            front["frontend<br/>nginx serving the Vite build<br/>index.html no-cache, hashed assets immutable"]
            back["backend<br/>Spring Boot fat jar<br/>Temurin 25 JRE (alpine)"]
        end

        subgraph internal["network money_flow_internal (internal: true)"]
            pg[("postgres:17<br/>volume pgdata")]
        end

        timer["systemd timer 03:30 UTC<br/>ops/backup-db.sh"]
        backups[("/root/backups<br/>*.sql.age, 14 days")]
    end

    internet --> traefik
    traefik -- "Host moneyflow.pctheone.com" --> front
    traefik -- "PathPrefix /api" --> back
    back --> pg
    timer -- "pg_dump | age (public key only)" --> backups
    pg -.-> timer
```

- The backend sits on both networks; Postgres only on the internal one, so the database is never reachable from outside.
- The API router gets the WAF; the static site only rate limiting and headers.
- Backups are encrypted with [age](https://age-encryption.org) using only the public key, so the server can write
  backups but not read them ([docs/backups.md](backups.md)). Before every deploy: `ops/backup-db.sh pre-deploy`.
- Configuration comes from `.env` on the server: `JWT_SECRET`, DB credentials, `OPENAI_API_KEY`,
  `APP_CORS_ALLOWED_ORIGINS`, `APP_ADMIN_OWNER_IDS`, and with #66 `MAILROOMLY_API_KEY`, `MAILROOMLY_FROM`,
  `APP_FRONTEND_URL`.

## 3. Backend components

Classic layered Spring app (`controllers → services → repositories → entities`), with three feature packages that
hold the AI work.

```mermaid
flowchart LR
    subgraph web["controllers (REST, /api)"]
        auth["Auth"]
        owner["Owner, Onboarding"]
        crud["Accounts, Categories,<br/>Transactions"]
        capture["Capture<br/>/capture/text, /voice"]
        agentc["Agent<br/>/agent/text, /voice (#63)"]
        port["Portfolio (#64)"]
        imp["Imports (#65)"]
        adm["Admin<br/>metrics, funnel (#61)"]
    end

    subgraph svc["services"]
        authS["AuthService<br/>RefreshTokenService<br/>PasswordReset (#66)"]
        txS["TransactionsService<br/>(balance kept in SQL)"]
        capS["capture/<br/>VoiceTranscription<br/>OpenAITextClient<br/>VoiceUsageService (quotas)"]
        tcs["TransactionCaptureService<br/>sentence → transaction"]
        agentS["agent/<br/>AgentService (tool loop)<br/>AgentModelClient<br/>7 AgentTools"]
        portS["PortfolioService<br/>implements PortfolioQueryService<br/>receipt reader, quotes"]
        impS["statementimport/<br/>parsers CSV/OFX, AI reader,<br/>reconciler, categorizer"]
    end

    repos[("repositories<br/>Spring Data JPA")]

    capture --> capS --> tcs --> txS
    agentc --> capS
    agentc --> agentS
    agentS -- "register_transaction" --> tcs
    agentS -- "reads" --> txS
    agentS -- "investment_positions" --> portS
    port --> portS
    imp --> impS --> txS
    auth --> authS
    crud --> txS
    txS --> repos
    portS --> repos
    impS --> repos
    authS --> repos
```

Conventions worth knowing before reading the code:

- **The owner always comes from the token.** Controllers read it from the security context; no endpoint takes an
  owner id, and repository queries are all scoped by it.
- **Money is `BigDecimal` / `NUMERIC`.** Amounts in different currencies are never summed, except in the portfolio,
  which converts with the official PTAX rate and says so.
- **Facts out, wording in the client.** Capture and agent responses carry a status and data; the PWA owns the copy in
  Portuguese and English.
- **Contracts between parallel features are interfaces.** The agent reads investments through
  `PortfolioQueryService` / `PortfolioPositionView`, so #63 and #64 were built in parallel and the agent says "coming
  soon" until the portfolio is merged.

## 4. Flows

### 4.1 Session: short access token, rotating refresh cookie

```mermaid
sequenceDiagram
    participant P as PWA
    participant A as API
    participant D as Postgres

    P->>A: POST /api/auth/login (email, password)
    A->>D: check BCrypt hash, create refresh token (store SHA-256 only)
    A-->>P: access JWT (15 min, kept in memory) + refresh cookie<br/>(HttpOnly, Secure, SameSite=Strict, path /api/auth, 30 days)
    Note over P: access JWT expires
    P->>A: POST /api/auth/refresh (cookie, Origin checked)
    A->>D: token valid and not rotated?
    alt valid
        A->>D: rotate: revoke old, store new
        A-->>P: new access JWT + new cookie
    else already rotated (stolen and reused)
        A->>D: revoke the whole session family
        A-->>P: 401
    end
```

Changing the password sets `owner.password_changed_at`, which invalidates every access token issued before it.

### 4.2 Capture: say it, get your screen back (#60, #67)

The capture screen is the PWA's `start_url`. Since #67 the request runs in the background: the person sees a
"captured" check as soon as they stop recording and can record the next one; the result arrives as an app-level toast
with Undo.

```mermaid
sequenceDiagram
    participant U as Owner
    participant P as PWA (Capture)
    participant A as API
    participant Q as VoiceUsageService
    participant O as OpenAI
    participant D as Postgres

    U->>P: hold mic, "gastei 25 no supermercado"
    P-->>U: check animation, mic free again
    P->>A: POST /api/agent/voice (audio/mp4 or webm, recent turns)
    A->>Q: consume voice quota (atomic upsert)
    alt over 20 today
        A-->>P: 429 LIMIT_REACHED (no paid call made)
    else allowed
        A->>O: transcribe audio
        O-->>A: text
        A->>A: agent tool loop (4.3)
        A->>D: insert transaction, balance ± amount
        A-->>P: answer + registered transactions (id, amount, category, description, account)
        P-->>U: toast "Gasto de € 25,00 em Supermercado" + Undo
    end
```

The direct path (`/api/capture/*`, still used by onboarding) skips the agent: one prompt
(`prompts/voice-parser.txt`) maps the sentence to an amount, one of **your** categories and optionally an account.
Rules that came from the eval: the category is picked by meaning, a missing account falls back to the one with most
transactions in the last 90 days, and a missing or ambiguous amount is answered with "não entendi" instead of a guess.

### 4.3 The agent: one model, seven tools (#63)

`AgentService` runs a bounded tool-calling loop on the OpenAI Responses API with strict JSON schemas.

```mermaid
sequenceDiagram
    participant C as AgentController
    participant S as AgentService
    participant M as OpenAI Responses API
    participant T as Tools (owner from token)

    C->>S: ask(ownerId, message, last 6 turns, today, language)
    loop up to 5 rounds, 8 tool calls
        S->>M: instructions + history + tools (strict, store=false, max 600 output tokens)
        M-->>S: function calls or final text
        S->>T: execute each call with AgentContext(ownerId, today)
        T-->>S: JSON result or {"error": ...}
    end
    Note over S,M: last round forces tool_choice=none, so the model must answer
    S-->>C: answer, registered transactions, tools used
```

| Tool | Does | Writes | Output contains third-party text |
|---|---|---|---|
| `spending_summary` | totals and ranked categories for a period | | |
| `monthly_totals` | income and expense month by month | | |
| `find_transactions` | lists transactions, optional text filter | | **yes**: descriptions (imported statements carry bank and payer text) |
| `account_balances` | balance per account and total per currency | | |
| `investment_positions` | Bitcoin position via `PortfolioQueryService` | | |
| `register_transaction` | one expense or income, through `TransactionCaptureService` | **yes** | |
| `create_category` | only after the owner agreed | **yes** | |

Guards in code today:

- **Tenant isolation by construction.** Tools get `AgentContext.ownerId()` from the JWT; no tool schema has an owner
  parameter.
- **Write lock after untrusted text.** Once `find_transactions` ran in a turn, write tools return an error and the
  model asks the owner to repeat the request. A crafted Pix description cannot make the agent register anything.
- **Budget per message.** 5 model rounds, 8 tool calls, 600 output tokens, 500 input characters, 6 history turns of
  600 characters each.
- **No invented numbers** (prompt rule): every amount must come from a tool result in the same conversation.
- **Partial failure is honest.** If the model call fails after something was registered, the API returns the
  registrations with `interrupted=true` (and Undo), not a 502 that invites a duplicate retry.
- **Logs carry counts, not content.** Rounds, tool names and tokens are logged; answers and amounts are not.

What is not there yet (moderation, per-owner token budgets, an audit trail of tool calls, evals for the agent) is
mapped in [improvements.md](improvements.md#ai-risks-and-guardrails).

### 4.4 Statement import: rules first, model last (#65)

```mermaid
flowchart LR
    up["Upload<br/>file + account"] --> fmt{"format"}
    fmt -- "OFX 1.x/2.x<br/>CSV Revolut, Nubank" --> parse["deterministic parser<br/>(no AI, no quota)"]
    fmt -- "PDF, photo,<br/>screenshot" --> ai["AiStatementReader<br/>model reads file → JSON lines<br/>counts as a text message"]
    parse --> rec["Reconcile<br/>running balance, or<br/>opening + lines = closing"]
    ai --> rec
    rec -- "mismatch" --> warn["warn; import only<br/>with acceptMismatch"]
    rec --> skip["skip own transfers and<br/>duplicates of voice entries<br/>(same amount, ±2 days)"]
    skip --> cat["Categorize in layers"]

    subgraph layers[" "]
        direction TB
        r1["1. learned rule<br/>category_rule"] --> r2["2. owner's history<br/>same merchant, ≥70% agreement"]
        r2 --> r3["3. LLM with owner's categories<br/>applied only if confidence ≥ 0.8"]
        r3 --> r4["4. ask the owner<br/>grouped by merchant"]
    end

    cat --> layers
    r4 -- "each answer becomes a rule" --> r1
    layers --> confirm["Confirm<br/>insert with statement date,<br/>adjust balance, delete review rows"]
```

The file is never stored or logged; review rows are deleted on confirm or discard, and abandoned reviews disappear
after 7 days (job at 04:30). The design target was "month 1 asks, month 2 categorizes alone", and the integration test
checks exactly that.

### 4.5 Bitcoin purchase from a receipt screenshot (#64)

```mermaid
sequenceDiagram
    participant U as Owner
    participant P as PWA (Investimentos)
    participant A as API
    participant O as OpenAI vision
    participant X as Binance / CoinGecko / PTAX

    U->>P: upload exchange receipt
    P->>A: POST /api/portfolio/operations/receipt (image)
    A->>O: read total, fee, applied, BTC qty, price, date/time
    O-->>A: fields (or 422: not a receipt)
    A-->>P: prefilled form, nothing saved
    U->>P: checks and confirms
    P->>A: POST /api/portfolio/operations
    A->>A: qty × price must match applied amount (2%)<br/>a sale cannot exceed the balance at its date
    A-->>P: saved
    P->>A: GET /api/portfolio
    A->>X: BTC price (cached in market_rate), EUR/BRL PTAX
    A-->>P: position, average price with fee, P/L (stale=true if quotes are down)
```

The model only proposes; the person confirms, and arithmetic checks catch a misread digit.

### 4.6 Password reset by email (#66)

`POST /api/auth/password-reset/request` always answers `202`, whether the email exists or not, and allows 3 requests per
email per hour. The token is single-use, valid for 30 minutes and stored only as SHA-256. Delivery goes through
Mailroomly with an idempotency key derived from the token hash. A successful reset ends every session and sends a
"password changed" notice after commit. Without `MAILROOMLY_API_KEY` nothing is sent and a warning is logged, so local
dev and CI need nothing.

## 5. Data model

```mermaid
erDiagram
    owner ||--o{ account : has
    owner ||--o{ category : has
    owner ||--o{ transactions : has
    owner ||--o{ recurring_payment : has
    owner ||--o{ refresh_token : has
    owner ||--o{ voice_usage : "daily counters"
    account ||--o{ transactions : "balance updated in SQL"
    category ||--o{ transactions : classifies
    recurring_payment |o--o{ transactions : "optional template"
    owner ||--o{ investment_position : "one per currency (#64)"
    investment_position ||--o{ investment_movement : "buys and sells"
    owner ||--o{ statement_import : "#65"
    statement_import ||--o{ statement_import_row : "deleted on confirm"
    owner ||--o{ category_rule : "learned (#65)"
    category ||--o{ category_rule : targets

    owner {
        int owner_id PK
        text email "login"
        text password "BCrypt"
        enum language
        enum onboarding_step
        timestamptz password_changed_at
        timestamptz created_at
    }
    account {
        int account_id PK
        text description
        numeric balance
        enum currency "BRL EUR USD"
        int display_number "per owner"
    }
    transactions {
        int transactions_id PK
        numeric amount
        enum operation_type "EXPENSE INCOME"
        date transaction_date
        text description
        timestamptz created_at
    }
    investment_movement {
        int movement_id PK
        timestamptz executed_at
        numeric amount "total incl. fee"
        numeric fee
        numeric btc_quantity
        numeric price
        varchar source "MANUAL RECEIPT"
    }
    category_rule {
        int rule_id PK
        varchar merchant_key
        varchar operation_type
    }
```

Support tables not drawn: `owner_sequence` (per-owner numbering filled by a trigger), `market_rate` (quote cache),
`password_reset_token` (#66). Every foreign key to `owner` cascades, so deleting an account deletes everything.

**Migrations.** Flyway owns the schema and Hibernate only validates it (`ddl-auto=validate`).

| Version | Where | Change |
|---|---|---|
| V1 to V11 | `main` | baseline, per-owner categories, currencies, refresh tokens, voice quota, terms, `created_at` |
| V12, V13 | #60 | text quota, per-owner `display_number` |
| V14 | #61 | `transactions.created_at` for the activation funnel |
| V15 | #62 | bot-only onboarding steps move to the PWA's accounts step. Telegram columns stay, unmapped, so a rollback needs no restore; a later migration drops them (keeping `password_reset_token`) |
| V16 | #64 | Bitcoin portfolio and quote cache |
| V17 | #65 | statement imports and learned rules (additive only) |

Flyway refuses a lower version after a higher one was applied, so the merge order is fixed: #62 → #64 → #65.

## 6. Where AI is used

Every model call in the system, what it receives and what limits it.

| Feature | Code | Model (config) | Sends to OpenAI | Quota | Can write data |
|---|---|---|---|---|---|
| Transcription | `capture/VoiceTranscriptionService` | `gpt-transcribe` | audio, up to 5 MB | voice, 20/day | no |
| Sentence parser | `capture/OpenAITextClient` + `prompts/voice-parser.txt` | `gpt-4o-mini` (constant) | sentence, owner's category and account names | text, 100/day | through `TransactionCaptureService` |
| Agent | `agent/AgentService` + `prompts/agent.txt` | `agent.model`, default `gpt-4o-mini` | message, 6 recent turns, tool results (amounts, categories, descriptions) | voice or text | yes, 2 tools, after validation |
| Receipt reader (#64) | `PortfolioService` | `portfolio.receipt-model`, default `gpt-4o-mini` | receipt image | text | no, the owner confirms |
| Statement reader (#65) | `statementimport/AiStatementReader` | `STATEMENT_READER_MODEL`, default `gpt-4o-mini` | full PDF or image | text | no, rows go to review |
| Import categorizer (#65) | `statementimport/StatementCategorizer` | `gpt-4o-mini` | merchant text, owner's categories and examples | none; at most 3 batches of 60 rows per import | only with confidence ≥ 0.8 |

Principles that hold across all of them:

1. **The model proposes, deterministic code decides.** Amounts are validated, categories must exist for that owner,
   balances move in SQL, and anything from an image or a PDF goes through a confirm screen.
2. **Quota before cost.** The counter is incremented atomically and checked before the paid call.
3. **Bounded context.** Only the current owner's names and numbers ever enter a prompt.
4. **Measured, not assumed.** The parser prompt was tuned against a fixed eval set with a holdout and an English set.

## 7. Security model

| Layer | Control |
|---|---|
| Edge | TLS (Let's Encrypt), Coraza WAF with OWASP CRS on `/api`, Traefik rate limit, security headers |
| Network | Postgres on an `internal: true` Docker network, never published |
| Identity | BCrypt passwords with a strength policy, 15 min access JWT in memory, 30-day rotating refresh cookie with reuse detection, Origin check on refresh and logout |
| Authorization | owner from the token on every query; admin endpoints gated by `app.admin-owner-ids` |
| Abuse | per-owner daily quotas on every paid AI call; per-email rate limit on password reset (#66) |
| Data at rest | backups encrypted with age (public key only on the server); field-level encryption proposed in [ADR 0001](adr/0001-criptografia-de-dados-financeiros.md) |
| Logs | no amounts, no answers, no statement content; counts and ids only |
| Privacy | data export (`GET /api/owner/export`), account deletion with cascade, versioned terms acceptance |

## 8. Delivery

**CI** (`.github/workflows/ci.yml`) runs on every PR: backend `./mvnw verify` on Temurin 25 against a real Postgres
17 service, and frontend `lint`, `test` (Vitest) and `build`.

**Local check on a real iPhone.** `scripts/dev-pwa.sh` creates a separate database, seeds a demo user, starts backend
and frontend and opens an HTTPS tunnel, because Safari only allows the microphone over HTTPS.
`scripts/verify/capture-e2e.sh` repeats the whole flow in headless Chrome with a fake microphone.

**Deploy.** On the VPS in `/opt/money-flow`: `ops/backup-db.sh pre-deploy`, pull, `docker compose up -d --build`,
watch the Flyway log. The restore of the pre-deploy backup is the rollback for any destructive migration.

**Open PR stack (2026-12-06).**

```mermaid
flowchart LR
    main(["main"]) --> p60["#60 PWA, voice capture,<br/>onboarding pt/en"]
    p60 --> p61["#61 admin<br/>activation funnel"]
    p61 --> p62["#62 remove Telegram<br/>(V15)"]
    p62 --> p63["#63 voice agent"]
    p63 --> p67["#67 async capture,<br/>chat, voice orb"]
    p62 --> p64["#64 Bitcoin portfolio<br/>(V16)"]
    p62 --> p65["#65 statement import<br/>(V17)"]
    p62 --> p66["#66 password reset<br/>by email"]
    main --> p68["#68 balance chart<br/>ends today"]
```

## 9. Decisions and why

| Decision | Why | Trade-off |
|---|---|---|
| PWA instead of a native app or a chat bot | one codebase, installable on iPhone, full control of the UI; the bot duplicated every feature | no push notifications on older iOS, microphone needs HTTPS |
| Remove Telegram (#62) | one channel to secure and evolve; the agent needed a real UI (cards, Undo, toasts) | bot users must move to the PWA; data kept unmapped for a safe rollback |
| openai-java Responses API, no framework | small surface, strict schemas, explicit loop that is easy to bound and test | provider lock-in; switching means rewriting `AgentModelClient` |
| One agent with tools, writes reuse the capture service | the same validation applies whether a transaction comes from a sentence, the agent or an import | two prompts to keep in sync (parser and agent) |
| `gpt-4o-mini` everywhere by default | cost per message in fractions of a cent; parser eval at 93% to 100% | small print in PDFs may need a bigger model (configurable) |
| Rules → history → LLM → ask, for imports | most rows never hit the model; every answer teaches a rule | first month asks more questions |
| No pgvector | the history layer does what vector search would (compare with what the owner already categorized) without changing the Postgres image | revisit if semantic search over descriptions is needed |
| Background capture (#67) | recording again should not wait for the network and the model | the result arrives later, so it needs a toast with Undo |
| Bitcoin only, receipt-first (#64) | matches how the owner actually invests; a screenshot is faster than typing eight fields | CDI and other assets are out for now |
| Self-hosted single VPS | low cost, full control, real ops experience | single point of failure; backups are the recovery plan |
