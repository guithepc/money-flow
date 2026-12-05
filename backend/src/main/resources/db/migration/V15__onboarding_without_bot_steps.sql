-- The Telegram bot is gone from the app, but its data stays for now: the chat link (telegram_chat_id, invite_*),
-- telegram_processed_update, password_reset_token and onboarding_draft are no longer mapped and are dropped by a
-- later migration, once the bot users have moved to the PWA. Keeping them lets the previous app version start
-- against this schema (ddl-auto=validate), so a rollback needs no restore.

-- The bot had two extra account steps the PWA doesn't know. Owners stopped there resume at the PWA's accounts
-- screen; the half-typed account in the bot's draft is discarded (nothing of it was saved as an account).
UPDATE owner
SET onboarding_step = 'ACCOUNT', onboarding_draft = NULL
WHERE onboarding_step IN ('ACCOUNT_CONFIRM', 'MORE_ACCOUNTS');
