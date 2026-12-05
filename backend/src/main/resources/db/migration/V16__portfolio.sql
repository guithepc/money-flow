-- Investment portfolio (PCT-117): Bitcoin and CDI-indexed fixed income, next to the accounts.
-- A position is one holding (a BTC wallet, a CDB at 110% of CDI); movements are what went in and out of it.
CREATE TABLE investment_position (
    position_id  SERIAL       PRIMARY KEY,
    owner_id     INTEGER      NOT NULL REFERENCES owner(owner_id) ON DELETE CASCADE,
    asset_type   VARCHAR(8)   NOT NULL CHECK (asset_type IN ('BTC', 'CDI')),
    label        VARCHAR(80)  NOT NULL,
    -- Currency the owner pays in. CDI positions are always BRL; a BTC position can be bought in EUR or BRL.
    currency     currency     NOT NULL,
    -- CDI only: share of the CDI the product pays (110.00 = 110%), and whether income tax applies (LCI/LCA are exempt).
    cdi_percent  NUMERIC(7,2),
    tax_exempt   BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (asset_type <> 'CDI' OR (cdi_percent IS NOT NULL AND cdi_percent > 0 AND currency = 'BRL'))
);
CREATE INDEX investment_position_owner ON investment_position(owner_id);

CREATE TABLE investment_movement (
    movement_id   SERIAL        PRIMARY KEY,
    position_id   INTEGER       NOT NULL REFERENCES investment_position(position_id) ON DELETE CASCADE,
    owner_id      INTEGER       NOT NULL REFERENCES owner(owner_id) ON DELETE CASCADE,
    kind          VARCHAR(16)   NOT NULL CHECK (kind IN ('CONTRIBUTION', 'WITHDRAWAL')),
    movement_date DATE          NOT NULL,
    -- Money in the position's currency: paid on a contribution (fee included), received on a withdrawal.
    amount        NUMERIC(19,2) NOT NULL CHECK (amount > 0),
    -- BTC only: coins bought or sold.
    btc_quantity  NUMERIC(20,8) CHECK (btc_quantity IS NULL OR btc_quantity > 0),
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX investment_movement_position ON investment_movement(position_id, movement_date);

-- Last known market values (BTC_EUR, BTC_BRL, EUR_BRL). When the API is down the app keeps showing these with their time.
CREATE TABLE market_rate (
    rate_key   VARCHAR(16)   PRIMARY KEY,
    value      NUMERIC(24,8) NOT NULL,
    priced_at  TIMESTAMPTZ   NOT NULL,
    source     VARCHAR(32)   NOT NULL
);

-- Daily CDI from the Central Bank (SGS series 12), in % per business day. One row per business day.
CREATE TABLE cdi_daily_rate (
    rate_date    DATE          PRIMARY KEY,
    rate_percent NUMERIC(12,8) NOT NULL
);
