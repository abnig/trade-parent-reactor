-- Standalone PostgreSQL cleanup matching the 2 December 2026 retirement review.
-- Run against the intended database after reconciling migration history.
-- Targets public; change the search_path below if the application uses another schema.
-- Refuses nonempty tables and unexpected dependencies; no CASCADE.
-- Does not modify flyway_schema_history or replace the Flyway upgrade process.
-- With psql: psql -X -v ON_ERROR_STOP=1 -d <database> -f scripts/drop_retired_tables.sql
BEGIN;
SET LOCAL search_path TO public;

DO $$
DECLARE
    retired_table TEXT;
    contains_rows BOOLEAN;
    target_schema TEXT := current_schema();
    retired_tables TEXT[] := ARRAY[
        'coin_order_identity',
        'coin_import_row',
        'coin_import_file_fund',
        'coin_import_period',
        'coin_import_file',
        'mutual_fund_order'
    ];
BEGIN
    -- Hold locks through the transaction so inserts cannot race the empty check.
    FOREACH retired_table IN ARRAY retired_tables LOOP
        IF to_regclass(format('%I.%I', target_schema, retired_table)) IS NOT NULL THEN
            EXECUTE format('LOCK TABLE %I.%I IN ACCESS EXCLUSIVE MODE', target_schema, retired_table);
            EXECUTE format('SELECT EXISTS (SELECT 1 FROM %I.%I)', target_schema, retired_table)
                INTO contains_rows;
            IF contains_rows THEN
                RAISE EXCEPTION 'V16 refuses to drop nonempty table %.%; archive and reconcile its data first',
                    target_schema, retired_table;
            END IF;
        END IF;
    END LOOP;

    -- Child tables precede parents. RESTRICT preserves unexpected external dependencies.
    FOREACH retired_table IN ARRAY retired_tables LOOP
        EXECUTE format('DROP TABLE IF EXISTS %I.%I RESTRICT', target_schema, retired_table);
    END LOOP;
END $$;

COMMIT;
