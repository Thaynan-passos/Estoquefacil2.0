package com.EstoqueFacil.EstoqueFacil.cluster;

/**
 * Resultado da aplicação de um evento remoto no banco local.
 */
public enum SyncApplyResult {
    APPLIED,
    ALREADY_APPLIED,
    CONFLICT_IGNORED_LWW,
    CONFLICT_SKIPPED
}
