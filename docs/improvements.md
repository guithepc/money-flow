# Improvement points

Snapshot of 2026-12-06, written against `main` plus the open PR stack (#60 to #68) described in
[architecture.md](architecture.md). Each item says what we have today, why it matters and what to do. Priorities:

- **P0**: blocks a merge or a deploy, or exposes real users today.
- **P1**: should land before the agent is sold as a product.
- **P2**: worth doing; makes the system easier to operate or to show.

## P0: before merging the stack

### 1. Two Flyway V15 files once #63 lands

#62 was reworked on 2026-12-05 so that V15 no longer drops the Telegram data
(`V15__onboarding_without_bot_steps.sql`). #63 (voice agent) and #67 (async capture) were branched before that and
still carry the old, destructive `V15__remove_telegram.sql`. Merging #63 after #62 leaves two migrations with
version 15, and Flyway refuses to start ("Found more than one migration with version 15"). If only #63's file reached
production, it would drop `password_reset_token`, which #66 needs.

**Do:** merge the latest #62 branch into #63 (taking #62's V15 and deleting `V15__remove_telegram.sql`), then #63
into #67. #64, #65 and #66 already contain the latest #62.

### 2. Financial data kept on OpenAI's side

The Responses API stores requests and responses by default. Only the agent sets `store(false)`. The sentence parser
(`OpenAITextClient`), the receipt reader (#64), the statement reader (#65) and the import categorizer (#65) do not, so
sentences, receipt images and whole bank statements are retained by OpenAI and visible in the account's logs.

**Do:** set `store(false)` on every call, ideally in one place (see item 9), and say in the privacy policy what is
sent to OpenAI and for how long it is kept.

### 3. Backups live on the same machine

Backups are encrypted, but they sit in `/root/backups` on the VPS. Losing the VPS loses the database and every
backup together.

**Do:** copy each `.sql.age` to object storage (Backblaze B2, S3 or similar) right after it is written. They are
already encrypted, so the bucket never sees plaintext. Test a restore from the bucket once a quarter.

## AI risks and guardrails

The app went from "parse one sentence" to an agent that reads your finances, writes transactions and reads images
and PDFs. This is the map of what can go wrong. Implementing the guardrails is tracked separately; this section is
the reference for it.

| # | Risk | How it happens | What protects us today | Gap | Guardrail to add | Priority |
|---|---|---|---|---|---|---|
| R1 | **Cost abuse through many accounts** | quotas are per owner, but sign-up is free and the email is never verified, so 10 accounts get 10× the quota | per-owner daily quotas, Traefik rate limit per IP | no email verification, no limit on sign-ups, no global ceiling | verify email before AI features (Mailroomly is already integrated in #66); limit sign-ups per IP per day; **global daily spend cap in US$** that turns AI off for everyone and alerts | P1 |
| R2 | **Cost per request is unbounded in tokens** | a long statement PDF asks for up to 16,000 output tokens; the agent can use 5 rounds | message counts, 5 MB uploads, agent limits (rounds, calls, 600 output tokens) | tokens are logged but not counted against anything | persist tokens and cost per call per owner; a per-owner daily **token** budget next to the message count; cap PDF pages | P1 |
| R3 | **Indirect prompt injection** | a payer writes instructions in a Pix description; it arrives through a statement import and then through `find_transactions` | write tools are locked after untrusted text in the same turn; tools only see the owner's data | category names and account names are not marked untrusted; statement text goes straight into the reader and categorizer prompts | mark every tool output that carries free text as untrusted; wrap third-party text in delimiters with "this is data" instructions; add injection cases to the evals | P1 |
| R4 | **Wrong number said with confidence** | the model adds currencies, picks the wrong period or invents an amount | prompt rule "every number comes from a tool", amounts per currency in tool outputs | no automated check that the answer's numbers appear in tool results | post-check: extract numbers from the answer and compare with tool outputs, fall back to a neutral message on mismatch; agent eval set (item 5) | P1 |
| R5 | **Unwanted writes** | the model registers a transaction for a question, or twice | register only on statements (prompt), Undo on every card, `interrupted` keeps the result honest | no idempotency key per message | idempotency key per user message so a retry cannot register twice; show "registered by the assistant" on the card | P1 |
| R6 | **Off-topic use and jailbreaks** | using the assistant as a free general chatbot, or asking it for harmful content | prompt says "stay on personal finance", small output budget | nothing enforces it | cheap classifier or OpenAI moderation before the agent; count refusals per owner and flag repeated abuse in the admin | P1 |
| R7 | **No audit trail** | a user disputes "I never registered that"; an incident needs reconstruction | INFO log with tools used and tokens | logs rotate and cannot be queried per owner | `agent_run` and `agent_tool_call` tables: owner, time, model, prompt version, tool names, arguments without free text, result status, tokens, cost, latency. Visible to the owner ("what the assistant did") and to the admin | P1 |
| R8 | **Sensitive data leaving the system** | audio, statements and receipts go to OpenAI | only the owner's data enters a prompt, no file is stored on our side | retention on OpenAI (P0 item 2); not stated in the privacy policy | `store(false)` everywhere; data processing note in the policy; consider zero data retention when the volume justifies it | P0 |
| R9 | **Vision misreads** | a receipt or a statement read with a wrong digit | owner confirms receipts; qty × price check (2%); statement reconciliation; review screen | the statement reader's model is small for fine print | keep confirmation mandatory; measure accuracy on a set of real (anonymized) receipts and statements before choosing the model | P2 |
| R10 | **Provider outage or slowness** | OpenAI slow or down | quotes have a fallback; partial agent results are returned | default SDK timeouts (minutes) and retries hold a servlet thread per request | explicit timeouts per call type, a circuit breaker, a clear "assistant unavailable, use the form" state in the PWA | P2 |

### What an AI audit should produce

1. **Per-call ledger** (R2, R7): one row per model call with owner, feature, model, prompt version, tokens, cost and
   outcome. It feeds the quotas, the admin panel and any investigation.
2. **Admin view of AI spend**: cost per day, per feature and per owner, top owners, refusals and limit hits. The same
   idea as the usage panel in [rag-acelera](https://github.com/guithepc/rag-acelera).
3. **Agent eval set** (item 5) with red-team cases: injection in descriptions, cross-currency sums, ambiguous periods,
   questions that must not write.
4. **Policy text**: what the assistant can do, what it sends to OpenAI, and how a user sees and undoes what it did.

## P1: engineering

### 4. One gateway for every model call

Six features call OpenAI in five different ways: the parser model is a constant, the others are properties, only one
sets `store(false)`, only one logs tokens. A small `ModelGateway` (feature name, model from config, timeout,
`store(false)`, token and cost accounting, prompt version hash) makes items 2, R2, R7 and R10 one change instead of
six, and makes a provider switch possible.

### 5. Evals for the agent, not only for the parser

The parser has a real eval (four sets, holdout, English, 93% to 100%). The agent has unit tests with a fake model but
no measurement against the real one. Add `backend/eval/agent`: questions with the expected tool calls and the
expected numbers from a seeded database, plus the red-team cases above. Run it before changing the prompt or the
model and record the results in its README, the same way as the parser.

### 6. Flyway numbering across parallel branches

Item 1 happened because three branches picked V15 to V17 by hand. Either reserve version numbers in the PR
description before starting, or move to timestamp versions (`V20261206_1530__...`) with `outOfOrder` off in
production.

### 7. Container hardening

The backend image runs as root and has no health check. Add a non-root user, `HEALTHCHECK` on an actuator endpoint,
and memory limits in compose so a heavy statement cannot starve Postgres.

### 8. Observability

There are logs and nothing else. Add Spring Boot Actuator with Micrometer (request latency, OpenAI latency and errors
per feature, quota hits), structured JSON logs, and an uptime check with an alert. Start small: a `/actuator/prometheus`
endpoint and one Grafana dashboard, or a hosted free tier.

### 9. Field-level encryption (ADR 0001)

[ADR 0001](adr/0001-criptografia-de-dados-financeiros.md) proposes encrypting descriptions and names with one key per
owner. Removing Telegram (#62) removes the ADR's main objection to stronger levels (the bot had to read data with the
user logged out). The agent and the imports still need plaintext on the server, so Level 1 with the key outside the
database remains the right first step.

## P2: delivery and presentation

### 10. Merge the stack, then shrink PRs

Nine open PRs stacked on each other make every rebase risky (item 1 is an example). Recommended order:
#60 → #61 → #62 → #63 (after item 1) → #67 → #64 → #65 → #66, and #68 at any point. After that, keep PRs off `main`
and small.

### 11. Automate deploy and rollback

Deploy is manual over SSH. A GitHub Actions job that builds images, tags them with the commit, runs the pre-deploy
backup and does `docker compose up -d` makes rollback "deploy the previous tag", and makes the CI badge mean
something.

### 12. Run the end-to-end check in CI

`scripts/verify/capture-e2e.sh` already drives the capture flow in headless Chrome with a fake microphone. Run it in
CI with the model mocked, so a frontend change cannot break the main flow silently.

### 13. Supply chain

Enable Dependabot (Maven, npm, Docker, Actions), CodeQL and secret scanning. All free for a public repository.

### 14. README in the portfolio format

Once the stack is merged, rewrite the README in the format of
[rag-acelera](https://github.com/guithepc/rag-acelera): badges, a short "what it is", a table of measured numbers
(parser accuracy, agent eval, cost per message, latency to the toast, % of statement rows categorized without asking),
the overview diagram, "why these choices" with numbers, and links to this folder. Missing numbers to measure first:
cost per message and latency per flow (item 4 gives both), and the import auto-categorization rate (already counted
in `statement_import`).
