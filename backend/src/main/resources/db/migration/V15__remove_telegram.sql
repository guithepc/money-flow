-- The Telegram bot is gone: the PWA is the only channel. Irreversible: take a backup (ops/backup-db.sh) before deploying.

-- Chat link and one-time invite (V1/V4), webhook idempotency (V5).
ALTER TABLE owner DROP COLUMN IF EXISTS telegram_chat_id;
ALTER TABLE owner DROP COLUMN IF EXISTS invite_uuid;
ALTER TABLE owner DROP COLUMN IF EXISTS invite_expiration;
DROP TABLE IF EXISTS telegram_processed_update;

-- Reset links were only ever delivered by the bot (V7). password_changed_at stays: it still ends old sessions.
DROP TABLE IF EXISTS password_reset_token;

-- The bot's account draft (V6) and its two extra onboarding steps. Owners stopped in the middle of the bot's
-- account step resume at the PWA's accounts screen.
ALTER TABLE owner DROP COLUMN IF EXISTS onboarding_draft;

ALTER TABLE owner ALTER COLUMN onboarding_step DROP DEFAULT;
ALTER TYPE onboarding_step RENAME TO onboarding_step_old;
CREATE TYPE onboarding_step AS ENUM ('LANGUAGE', 'ACCOUNT', 'TUTORIAL', 'DONE');
ALTER TABLE owner ALTER COLUMN onboarding_step TYPE onboarding_step USING (
    CASE WHEN onboarding_step::text IN ('ACCOUNT_CONFIRM', 'MORE_ACCOUNTS') THEN 'ACCOUNT'
         ELSE onboarding_step::text END
)::onboarding_step;
ALTER TABLE owner ALTER COLUMN onboarding_step SET DEFAULT 'LANGUAGE';
DROP TYPE onboarding_step_old;
