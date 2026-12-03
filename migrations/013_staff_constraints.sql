BEGIN;

CREATE UNIQUE INDEX IF NOT EXISTS
    uq_users_username_lower
ON users (LOWER(username));

ALTER TABLE users
    ADD CONSTRAINT chk_users_username_not_blank
    CHECK (
        username IS NOT NULL
        AND BTRIM(username) <> ''
    );

ALTER TABLE users
    ADD CONSTRAINT chk_users_full_name_not_blank
    CHECK (
        full_name IS NOT NULL
        AND BTRIM(full_name) <> ''
    );

CREATE OR REPLACE FUNCTION update_staff_timestamp()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = CURRENT_TIMESTAMP;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_staff_updated_at ON users;

CREATE TRIGGER trg_staff_updated_at
BEFORE UPDATE ON users
FOR EACH ROW
EXECUTE FUNCTION update_staff_timestamp();

COMMIT;
