-- Investments are Bitcoin only for now (decided 2026-12-06): CDI positions and the CDI history go away.
-- Each Bitcoin operation keeps what the exchange receipt shows: total, fee, price and the exact time.
DELETE FROM investment_position WHERE asset_type <> 'BTC';
DROP TABLE cdi_daily_rate;

ALTER TABLE investment_position DROP CONSTRAINT IF EXISTS investment_position_check;
ALTER TABLE investment_position DROP CONSTRAINT IF EXISTS investment_position_asset_type_check;
ALTER TABLE investment_position DROP COLUMN asset_type;
ALTER TABLE investment_position DROP COLUMN cdi_percent;
ALTER TABLE investment_position DROP COLUMN tax_exempt;
-- One Bitcoin position per owner and currency (bought in BRL or in EUR); created with the first operation.
-- Positions created before this rule are folded into the oldest one of the same owner and currency.
UPDATE investment_movement m SET position_id = keep.position_id
FROM investment_position p,
     (SELECT owner_id, currency, MIN(position_id) AS position_id FROM investment_position GROUP BY owner_id, currency) keep
WHERE m.position_id = p.position_id AND p.owner_id = keep.owner_id AND p.currency = keep.currency
  AND p.position_id <> keep.position_id;
DELETE FROM investment_position p
WHERE p.position_id <> (SELECT MIN(q.position_id) FROM investment_position q WHERE q.owner_id = p.owner_id AND q.currency = p.currency);
CREATE UNIQUE INDEX investment_position_owner_currency ON investment_position(owner_id, currency);

-- amount stays the money that moved: paid on a buy (fee included, "Total da transação"), received on a sale.
-- fee is the exchange fee inside it, so the applied value is amount - fee on a buy.
ALTER TABLE investment_movement ADD COLUMN fee NUMERIC(19,2) NOT NULL DEFAULT 0 CHECK (fee >= 0);
ALTER TABLE investment_movement ADD COLUMN price NUMERIC(24,8) CHECK (price IS NULL OR price > 0);
ALTER TABLE investment_movement ADD COLUMN executed_at TIMESTAMPTZ;
UPDATE investment_movement SET executed_at = movement_date::timestamp AT TIME ZONE 'America/Sao_Paulo';
ALTER TABLE investment_movement ALTER COLUMN executed_at SET NOT NULL;
ALTER TABLE investment_movement ALTER COLUMN btc_quantity SET NOT NULL;
-- MANUAL: typed by the owner; RECEIPT: read from a screenshot of the exchange receipt, then confirmed.
ALTER TABLE investment_movement ADD COLUMN source VARCHAR(16) NOT NULL DEFAULT 'MANUAL' CHECK (source IN ('MANUAL', 'RECEIPT'));
