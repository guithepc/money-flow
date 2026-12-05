-- When the transaction was registered (PCT-67, activation funnel). `timestamp` is the date the user says the
-- money moved and can be backdated ("ontem gastei 50"), so it cannot measure time-to-first-transaction.
-- Not mapped in TransactionsEntity (ddl-auto=validate tolerates extra columns); every insert gets DEFAULT now().
--
-- Two statements on purpose: "ADD COLUMN ... DEFAULT now()" in one go would stamp every existing row with the
-- migration time (Postgres 11+ evaluates the default once for them). Existing rows must stay NULL so the funnel
-- falls back to their `timestamp`. Additive, so a rollback of the application does not need a rollback of this.
ALTER TABLE transactions ADD COLUMN created_at TIMESTAMP;
ALTER TABLE transactions ALTER COLUMN created_at SET DEFAULT now();
