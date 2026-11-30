-- When the transaction was registered (PCT-67, activation funnel). `timestamp` is the date the user says the
-- money moved and can be backdated ("ontem gastei 50"), so it cannot measure time-to-first-transaction.
-- Not mapped in TransactionsEntity (ddl-auto=validate tolerates extra columns); every insert gets DEFAULT now().
-- Existing rows stay NULL: the funnel falls back to `timestamp` for them. Additive, so a rollback of the
-- application does not need a rollback of this migration.
ALTER TABLE transactions ADD COLUMN created_at TIMESTAMP DEFAULT now();
