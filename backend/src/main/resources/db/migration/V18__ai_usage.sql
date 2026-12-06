-- One row per paid OpenAI call (AI guardrails P0). Feeds the global daily budget and the AI audit:
-- who used which feature, with which model, how many tokens and at what estimated cost.
-- Never stores prompts, answers, descriptions or amounts.
CREATE TABLE ai_usage (
    ai_usage_id   BIGSERIAL PRIMARY KEY,
    owner_id      INTEGER REFERENCES owner (owner_id) ON DELETE SET NULL,
    feature       VARCHAR(20)    NOT NULL,
    model         VARCHAR(80)    NOT NULL,
    input_tokens  INTEGER        NOT NULL DEFAULT 0,
    output_tokens INTEGER        NOT NULL DEFAULT 0,
    cost_usd      NUMERIC(12, 6) NOT NULL DEFAULT 0,
    duration_ms   INTEGER        NOT NULL DEFAULT 0,
    success       BOOLEAN        NOT NULL,
    created_at    TIMESTAMPTZ    NOT NULL DEFAULT now()
);

CREATE INDEX ai_usage_created_at_idx ON ai_usage (created_at);
CREATE INDEX ai_usage_owner_created_at_idx ON ai_usage (owner_id, created_at);
