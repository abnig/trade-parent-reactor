-- Shared market data: intentionally independent of users and broker accounts.
CREATE TABLE upstox_historical_candle (
    instrument_key TEXT NOT NULL CHECK (btrim(instrument_key) <> ''),
    candle_unit TEXT NOT NULL,
    candle_interval INTEGER NOT NULL,
    candle_time TIMESTAMPTZ NOT NULL,
    open_price NUMERIC NOT NULL,
    high_price NUMERIC NOT NULL,
    low_price NUMERIC NOT NULL,
    close_price NUMERIC NOT NULL,
    volume BIGINT NOT NULL CHECK (volume >= 0),
    open_interest BIGINT NOT NULL CHECK (open_interest >= 0),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (instrument_key, candle_unit, candle_interval, candle_time),
    CONSTRAINT ck_upstox_candle_interval CHECK (
        (candle_unit = 'minutes' AND candle_interval BETWEEN 1 AND 300)
        OR (candle_unit = 'hours' AND candle_interval BETWEEN 1 AND 5)
        OR (candle_unit IN ('days', 'weeks', 'months') AND candle_interval = 1)
    )
);

COMMENT ON TABLE upstox_historical_candle IS
    'Global Upstox OHLC candles shared by all users; no account or owner relationship.';
COMMENT ON COLUMN upstox_historical_candle.candle_time IS
    'Candle array element 0: offset timestamp; use Asia/Kolkata when deriving the Indian market date.';
