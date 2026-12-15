package com.EstoqueFacil.EstoqueFacil.security;

/**
 * Claims extraídas e validadas de um token JWT stateless.
 */
public record JwtClaims(
        int funcionarioId,
        String cpf,
        String nome,
        String cargo,
        long issuedAtEpochSec,
        long expiresAtEpochSec
) {
}
