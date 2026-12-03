--liquibase formatted sql

--changeset nhd:ticker-list-effective-versions splitStatements:false
ALTER TABLE re.job_runner DROP CONSTRAINT IF EXISTS fk_job_runner_ticker_list;

ALTER TABLE re.ticker_list
    DROP CONSTRAINT IF EXISTS ticker_list_name_key,
    ALTER COLUMN active_from SET DEFAULT CURRENT_DATE;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_catalog.pg_constraint
        WHERE conrelid = 're.ticker_list'::regclass AND conname = 'ticker_list_name_active_from_key'
    ) THEN
        ALTER TABLE re.ticker_list ADD CONSTRAINT ticker_list_name_active_from_key UNIQUE (name, active_from);
    END IF;
END;
$$;
