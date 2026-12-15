package com.EstoqueFacil.EstoqueFacil.cluster;

/**
 * Papéis possíveis de um nó no protocolo de consenso Raft.
 */
public enum RaftRole {
    FOLLOWER,
    CANDIDATE,
    LEADER
}
