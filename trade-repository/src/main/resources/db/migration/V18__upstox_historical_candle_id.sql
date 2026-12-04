-- Preserve candle identity for existing ON CONFLICT writers.
ALTER TABLE upstox_historical_candle
    ADD COLUMN candle_id BIGINT GENERATED ALWAYS AS IDENTITY;

ALTER TABLE upstox_historical_candle
    ADD CONSTRAINT uq_upstox_historical_candle_series_time
        UNIQUE (instrument_key, candle_unit, candle_interval, candle_time),
    DROP CONSTRAINT upstox_historical_candle_pkey,
    ADD CONSTRAINT upstox_historical_candle_pkey PRIMARY KEY (candle_id);
