package com.EstoqueFacil.EstoqueFacil.cluster;

/**
 * Requisição de voto enviada por um nó candidato durante eleição Raft.
 */
public record RaftVoteRequest(
        long term,
        int candidateId,
        String candidateUrl,
        long lastLogSeq
) {
}
