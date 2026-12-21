
BEGIN;
SELECT pg_advisory_xact_lock(7461001); -- Transaction scoped advisory lock

CREATE TABLE IF NOT EXISTS server_session (
    session_id      UUID            PRIMARY KEY,
    server_name     TEXT            NOT NULL,               -- 'homeworld' or 'otherworld'
    started_at      TIMESTAMPTZ     NOT NULL DEFAULT now(),
    last_seen       TIMESTAMPTZ     NOT NULL DEFAULT now()  -- heartbeat modifier for crash protection
);

CREATE TABLE IF NOT EXISTS player_state (
    player_uuid     UUID            PRIMARY KEY,
    inventory       BYTEA           NOT NULL DEFAULT '\x'::bytea,
    held_slot       INTEGER         NOT NULL DEFAULT 0,     -- Should be between 0 and 8, but not enforced
    xp_level        INTEGER         NOT NULL DEFAULT 0,
    xp_progress     REAL            NOT NULL DEFAULT 0,
    owner_session   UUID            REFERENCES server_session (session_id) ON DELETE SET NULL,
    owner_epoch     BIGINT          NOT NULL DEFAULT 0,     -- fencing token, +1 on every claim
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS player_state_history (
    id              BIGINT          GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    player_uuid     UUID            NOT NULL,
    inventory       BYTEA           NOT NULL DEFAULT '\x'::bytea,
    held_slot       INTEGER         NOT NULL DEFAULT 0,     -- Should be between 0 and 8, but not enforced
    xp_level        INTEGER         NOT NULL DEFAULT 0,
    xp_progress     REAL            NOT NULL DEFAULT 0,
    reason          TEXT            NOT NULL,               -- 'TRANSFER', 'AUTOSAVE', 'SHUTDOWN', 'QUIT'
    server_name     TEXT            NOT NULL,
    saved_at        TIMESTAMPTZ     NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS player_state_history_lookup
    ON player_state_history (player_uuid, saved_at DESC);

COMMIT;
