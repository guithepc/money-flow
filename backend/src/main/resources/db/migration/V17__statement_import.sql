-- Bank statement import (PCT-118). Additive: three new tables, nothing existing changes.
--
-- statement_import: one uploaded statement. While PENDING it holds its rows for review; on confirm (or discard) the
-- rows are deleted and only the counters stay, for the "% auto-categorized per import" metric. The file itself is
-- never stored.
CREATE TABLE statement_import (
    import_id          SERIAL PRIMARY KEY,
    owner_id           INT NOT NULL REFERENCES owner(owner_id) ON DELETE CASCADE,
    account_id         INT NOT NULL REFERENCES account(account_id) ON DELETE CASCADE,
    format             VARCHAR(32) NOT NULL,
    status             VARCHAR(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'CONFIRMED', 'DISCARDED')),
    reconciliation     VARCHAR(16) NOT NULL CHECK (reconciliation IN ('OK', 'MISMATCH', 'UNAVAILABLE')),
    opening_balance    NUMERIC,
    closing_balance    NUMERIC,
    period_start       DATE,
    period_end         DATE,
    total_rows         INT NOT NULL DEFAULT 0,
    -- Lines in another currency than the account (multi-currency Revolut export): left out, counted to tell the user.
    skipped_other_currency INT NOT NULL DEFAULT 0,
    imported_rows      INT NOT NULL DEFAULT 0,
    auto_categorized   INT NOT NULL DEFAULT 0,
    user_categorized   INT NOT NULL DEFAULT 0,
    corrected          INT NOT NULL DEFAULT 0,
    created_at         TIMESTAMP NOT NULL DEFAULT now(),
    finished_at        TIMESTAMP
);

CREATE INDEX statement_import_owner_idx ON statement_import (owner_id, status);

-- One statement line waiting for review. amount is always positive; operation_type says the direction.
-- action IMPORT with category_id NULL = the user still has to answer it.
CREATE TABLE statement_import_row (
    row_id                 SERIAL PRIMARY KEY,
    import_id              INT NOT NULL REFERENCES statement_import(import_id) ON DELETE CASCADE,
    position               INT NOT NULL,
    booked_on              DATE NOT NULL,
    description            VARCHAR(255) NOT NULL,
    merchant_key           VARCHAR(255) NOT NULL,
    amount                 NUMERIC NOT NULL CHECK (amount > 0),
    operation_type         VARCHAR(16) NOT NULL CHECK (operation_type IN ('EXPENSE', 'INCOME')),
    action                 VARCHAR(16) NOT NULL CHECK (action IN ('IMPORT', 'SKIP')),
    skip_reason            VARCHAR(16) CHECK (skip_reason IN ('DUPLICATE', 'TRANSFER', 'USER')),
    category_id            INT REFERENCES category(category_id) ON DELETE SET NULL,
    category_source        VARCHAR(16) CHECK (category_source IN ('RULE', 'HISTORY', 'LLM', 'USER')),
    suggested_category_id  INT REFERENCES category(category_id) ON DELETE SET NULL,
    duplicate_of           INT REFERENCES transactions(transactions_id) ON DELETE SET NULL
);

CREATE INDEX statement_import_row_import_idx ON statement_import_row (import_id, position);

-- What the user taught: "PINGO DOCE" -> Mercado. category_id NULL = always skip (transfer between own accounts).
-- Per direction: a purchase and its refund from the same merchant are answered separately.
CREATE TABLE category_rule (
    rule_id         SERIAL PRIMARY KEY,
    owner_id        INT NOT NULL REFERENCES owner(owner_id) ON DELETE CASCADE,
    merchant_key    VARCHAR(255) NOT NULL,
    operation_type  VARCHAR(16) NOT NULL CHECK (operation_type IN ('EXPENSE', 'INCOME')),
    category_id     INT REFERENCES category(category_id) ON DELETE CASCADE,
    created_at      TIMESTAMP NOT NULL DEFAULT now(),
    updated_at      TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT category_rule_owner_key UNIQUE (owner_id, merchant_key, operation_type)
);
