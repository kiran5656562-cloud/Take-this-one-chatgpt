-- Shadow Chess License & @ShadowChessKeyBot Schema
-- Safe additive migration: preserves any existing rows if re-applied.

CREATE TABLE IF NOT EXISTS telegram_users (
    telegram_user_id TEXT PRIMARY KEY,
    username TEXT,
    last_batch_issued_at INTEGER NOT NULL DEFAULT 0,
    total_batches INTEGER NOT NULL DEFAULT 0,
    created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS license_batches (
    id TEXT PRIMARY KEY,
    telegram_user_id TEXT NOT NULL,
    issued_at INTEGER NOT NULL,
    key_count INTEGER NOT NULL DEFAULT 5
);

CREATE TABLE IF NOT EXISTS license_keys (
    key_hash TEXT PRIMARY KEY,
    batch_id TEXT NOT NULL,
    telegram_user_id TEXT NOT NULL,
    issued_at INTEGER NOT NULL,
    activated_at INTEGER,
    expires_at INTEGER,
    device_id_hash TEXT,
    revoked_at INTEGER,
    revoke_reason TEXT,
    last_verified_at INTEGER
);

CREATE INDEX IF NOT EXISTS idx_license_keys_user ON license_keys(telegram_user_id);
CREATE INDEX IF NOT EXISTS idx_license_keys_batch ON license_keys(batch_id);
CREATE INDEX IF NOT EXISTS idx_license_keys_device ON license_keys(device_id_hash);
CREATE INDEX IF NOT EXISTS idx_license_keys_expires ON license_keys(expires_at);
