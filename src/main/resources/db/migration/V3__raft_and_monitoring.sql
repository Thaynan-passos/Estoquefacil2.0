-- =============================================================================
-- V3 — Estado persistente de consenso Raft e registro de auditoria de backups
-- =============================================================================

CREATE TABLE IF NOT EXISTS public.cluster_raft_state (
    node_id      INTEGER     PRIMARY KEY,
    current_term BIGINT      NOT NULL DEFAULT 0,
    voted_for    INTEGER,
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

CREATE TABLE IF NOT EXISTS public.cluster_backup_log (
    id          BIGSERIAL    PRIMARY KEY,
    node_id     INTEGER      NOT NULL,
    backup_file VARCHAR(255) NOT NULL,
    backup_type VARCHAR(32)  NOT NULL,
    size_bytes  BIGINT       NOT NULL DEFAULT 0,
    sha256      VARCHAR(64),
    status      VARCHAR(32)  NOT NULL,
    details     TEXT,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);

CREATE INDEX IF NOT EXISTS idx_cluster_backup_log_created_at
    ON public.cluster_backup_log (created_at DESC);
