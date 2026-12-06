-- Bitcoin investments (PCT-117), next to the accounts. Bitcoin only for now (CDI dropped on 2026-12-06).
-- A position is the owner's Bitcoin bought in one currency; movements are its buys and sales as the
-- exchange receipt shows them.
CREATE TABLE investment_position (
    position_id  SERIAL       PRIMARY KEY,
    owner_id     INTEGER      NOT NULL REFERENCES owner(owner_id) ON DELETE CASCADE,
    label        VARCHAR(80)  NOT NULL,
    -- Currency the owner pays in: BRL or EUR. One position per owner and currency, created with its first operation.
    currency     currency     NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    UNIQUE (owner_id, currency)
);

CREATE TABLE investment_movement (
    movement_id   SERIAL        PRIMARY KEY,
    position_id   INTEGER       NOT NULL REFERENCES investment_position(position_id) ON DELETE CASCADE,
    owner_id      INTEGER       NOT NULL REFERENCES owner(owner_id) ON DELETE CASCADE,
    kind          VARCHAR(16)   NOT NULL CHECK (kind IN ('CONTRIBUTION', 'WITHDRAWAL')),
    executed_at   TIMESTAMPTZ   NOT NULL,
    -- Day of executed_at in Brazil.
    movement_date DATE          NOT NULL,
    -- Money that moved, fee included: paid on a buy ("Total da transação"), received on a sale.
    amount        NUMERIC(19,2) NOT NULL CHECK (amount > 0),
    -- Exchange fee inside amount: the applied value is amount - fee on a buy, amount + fee on a sale.
    fee           NUMERIC(19,2) NOT NULL DEFAULT 0 CHECK (fee >= 0),
    btc_quantity  NUMERIC(20,8) NOT NULL CHECK (btc_quantity > 0),
    -- Price of 1 BTC in the position's currency, when the receipt or the owner gave it.
    price         NUMERIC(24,8) CHECK (price IS NULL OR price > 0),
    -- MANUAL: typed by the owner; RECEIPT: read from a screenshot of the receipt, then confirmed.
    source        VARCHAR(16)   NOT NULL DEFAULT 'MANUAL' CHECK (source IN ('MANUAL', 'RECEIPT')),
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);
CREATE INDEX investment_movement_position ON investment_movement(position_id, executed_at);

-- Last known market values (BTC_EUR, BTC_BRL, EUR_BRL). When the API is down the app keeps showing these with their time.
CREATE TABLE market_rate (
    rate_key   VARCHAR(16)   PRIMARY KEY,
    value      NUMERIC(24,8) NOT NULL,
    priced_at  TIMESTAMPTZ   NOT NULL,
    source     VARCHAR(32)   NOT NULL
);
