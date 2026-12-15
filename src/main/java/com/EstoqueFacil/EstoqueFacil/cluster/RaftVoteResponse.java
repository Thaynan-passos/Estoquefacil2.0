package com.EstoqueFacil.EstoqueFacil.cluster;

/**
 * Resposta de voto de um par durante eleição Raft.
 */
public record RaftVoteResponse(
        long term,
        boolean voteGranted,
        int responderId
) {
}
