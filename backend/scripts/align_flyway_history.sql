-- Run once before upgrading a database that applied V1__create_product.sql.
DO $$
BEGIN
    LOCK TABLE flyway_schema_history IN EXCLUSIVE MODE;

    IF EXISTS (SELECT 1 FROM flyway_schema_history WHERE version = '1') THEN
        IF EXISTS (SELECT 1 FROM flyway_schema_history WHERE version = '20261230130257') THEN
            RAISE EXCEPTION 'Both product migration versions exist. Check Flyway history.';
        END IF;

        UPDATE flyway_schema_history
        SET version = '20261230130257', script = 'V20261230130257__create_product.sql'
        WHERE version = '1' AND script = 'V1__create_product.sql'
          AND checksum = 427204109 AND success;

        IF NOT FOUND THEN
            RAISE EXCEPTION 'Unexpected version 1 migration or checksum. Check Flyway history.';
        END IF;
    END IF;
END $$;
