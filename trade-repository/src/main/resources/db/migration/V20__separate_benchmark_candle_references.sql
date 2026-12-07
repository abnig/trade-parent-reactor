-- Preserve SENSEX links and move any already-linked Nifty 50 candles to their own column.
-- Refuse to mislabel or discard references to other instruments.
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM (
            SELECT candle_id FROM mutual_fund_txn
            UNION ALL
            SELECT candle_id FROM mutual_fund_value
        ) links
        JOIN upstox_historical_candle c ON c.candle_id = links.candle_id
        WHERE c.instrument_key NOT IN ('BSE_INDEX|SENSEX', 'NSE_INDEX|Nifty 50')
    ) THEN
        RAISE EXCEPTION 'Existing candle references include an unsupported benchmark; reconcile them before V20';
    END IF;
END $$;

ALTER TABLE mutual_fund_txn RENAME COLUMN candle_id TO sensex_candle_id;
ALTER TABLE mutual_fund_value RENAME COLUMN candle_id TO sensex_candle_id;
ALTER TABLE mutual_fund_txn RENAME CONSTRAINT fk_mutual_fund_txn_candle TO fk_mutual_fund_txn_sensex_candle;
ALTER TABLE mutual_fund_value RENAME CONSTRAINT fk_mutual_fund_value_candle TO fk_mutual_fund_value_sensex_candle;
ALTER INDEX idx_mutual_fund_txn_candle RENAME TO idx_mutual_fund_txn_sensex_candle;
ALTER INDEX idx_mutual_fund_value_candle RENAME TO idx_mutual_fund_value_sensex_candle;

ALTER TABLE mutual_fund_txn
    ADD COLUMN nifty50_candle_id BIGINT,
    ADD CONSTRAINT fk_mutual_fund_txn_nifty50_candle FOREIGN KEY (nifty50_candle_id)
        REFERENCES upstox_historical_candle (candle_id);
ALTER TABLE mutual_fund_value
    ADD COLUMN nifty50_candle_id BIGINT,
    ADD CONSTRAINT fk_mutual_fund_value_nifty50_candle FOREIGN KEY (nifty50_candle_id)
        REFERENCES upstox_historical_candle (candle_id);

CREATE INDEX idx_mutual_fund_txn_nifty50_candle ON mutual_fund_txn (nifty50_candle_id);
CREATE INDEX idx_mutual_fund_value_nifty50_candle ON mutual_fund_value (nifty50_candle_id);

UPDATE mutual_fund_txn t
SET nifty50_candle_id = t.sensex_candle_id, sensex_candle_id = NULL
FROM upstox_historical_candle c
WHERE c.candle_id = t.sensex_candle_id AND c.instrument_key = 'NSE_INDEX|Nifty 50';

UPDATE mutual_fund_value v
SET nifty50_candle_id = v.sensex_candle_id, sensex_candle_id = NULL
FROM upstox_historical_candle c
WHERE c.candle_id = v.sensex_candle_id AND c.instrument_key = 'NSE_INDEX|Nifty 50';
