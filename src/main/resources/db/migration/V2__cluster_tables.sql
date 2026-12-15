-- =============================================================================
-- V2 — Infraestrutura de sincronização Multi-Master
-- Criada pelo Flyway para bancos novos. Em nós já existentes o
-- ClusterDatabaseBootstrap verifica IF NOT EXISTS e é idempotente.
-- =============================================================================

-- Sequence global de eventos de origem (particionada por nó no bootstrap)
CREATE SEQUENCE IF NOT EXISTS public.sync_origin_seq
    START 1 INCREMENT 1;

-- Outbox de eventos capturados pelos triggers
CREATE TABLE IF NOT EXISTS public.sync_event (
    id          BIGSERIAL    PRIMARY KEY,
    origin_node INTEGER      NOT NULL,
    origin_seq  BIGINT       NOT NULL,
    tx_id       BIGINT       NOT NULL,
    table_name  VARCHAR(64)  NOT NULL,
    operation   VARCHAR(10)  NOT NULL,
    row_key     VARCHAR(255) NOT NULL,
    row_data    JSONB        NOT NULL,
    occurred_at TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT uq_sync_event_origin UNIQUE (origin_node, origin_seq)
);

CREATE INDEX IF NOT EXISTS idx_sync_event_origin_seq
    ON public.sync_event (origin_node, origin_seq);

-- Maior seq aplicada/originada por nó de origem
CREATE TABLE IF NOT EXISTS public.sync_node_cursor (
    origin_node      INTEGER     PRIMARY KEY,
    last_applied_seq BIGINT      NOT NULL DEFAULT 0,
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

-- Versão atual de cada linha para resolução LWW
CREATE TABLE IF NOT EXISTS public.sync_row_version (
    table_name       VARCHAR(64)  NOT NULL,
    row_key          VARCHAR(255) NOT NULL,
    last_occurred_at TIMESTAMPTZ  NOT NULL,
    last_origin_node INTEGER      NOT NULL,
    PRIMARY KEY (table_name, row_key)
);

-- Registro de conflitos detectados durante a replicação
CREATE TABLE IF NOT EXISTS public.sync_conflict (
    id          BIGSERIAL   PRIMARY KEY,
    origin_node INTEGER     NOT NULL,
    origin_seq  BIGINT      NOT NULL,
    table_name  VARCHAR(64) NOT NULL,
    operation   VARCHAR(10) NOT NULL,
    row_key     VARCHAR(255) NOT NULL,
    row_data    JSONB        NOT NULL,
    resolution  VARCHAR(64)  NOT NULL,
    details     TEXT,
    detected_at TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp()
);
