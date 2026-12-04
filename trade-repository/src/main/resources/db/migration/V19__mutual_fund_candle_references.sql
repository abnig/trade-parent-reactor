ALTER TABLE mutual_fund_txn
    ADD COLUMN candle_id BIGINT,
    ADD CONSTRAINT fk_mutual_fund_txn_candle FOREIGN KEY (candle_id)
        REFERENCES upstox_historical_candle (candle_id);

ALTER TABLE mutual_fund_value
    ADD COLUMN candle_id BIGINT,
    ADD CONSTRAINT fk_mutual_fund_value_candle FOREIGN KEY (candle_id)
        REFERENCES upstox_historical_candle (candle_id);

CREATE INDEX idx_mutual_fund_txn_candle ON mutual_fund_txn (candle_id);
CREATE INDEX idx_mutual_fund_value_candle ON mutual_fund_value (candle_id);
