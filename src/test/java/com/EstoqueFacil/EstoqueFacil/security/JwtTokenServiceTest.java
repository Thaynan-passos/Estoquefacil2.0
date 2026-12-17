package com.EstoqueFacil.EstoqueFacil.security;

import com.EstoqueFacil.EstoqueFacil.model.Cargo;
import com.EstoqueFacil.EstoqueFacil.model.Funcionario;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtTokenServiceTest {

    @Test
    void deveGerarEValidarTokenJwtStateless() {
        JwtTokenService service = new JwtTokenService("segredo-teste-jwt-com-mais-de-32-bytes", 3600);
        Funcionario f = new Funcionario();
        f.setIdFuncionario(42);
        f.setCpf("12345678909");
        f.setNome("Maria Gerente");
        f.setCargo(Cargo.GERENTE);

        String token = service.generateToken(f);
        Optional<JwtClaims> claims = service.validateAndParse(token);

        assertTrue(claims.isPresent());
        assertEquals(42, claims.get().funcionarioId());
        assertEquals("12345678909", claims.get().cpf());
        assertEquals("Maria Gerente", claims.get().nome());
        assertEquals("GERENTE", claims.get().cargo());
    }

    @Test
    void deveRejeitarTokenAdulteradoOuDeOutroSegredo() {
        JwtTokenService serviceA = new JwtTokenService("segredo-A-de-teste-com-mais-de-32-bytes", 3600);
        JwtTokenService serviceB = new JwtTokenService("segredo-B-de-teste-com-mais-de-32-bytes", 3600);

        Funcionario f = new Funcionario();
        f.setIdFuncionario(1);
        f.setCpf("12345678909");
        f.setNome("Operador");
        f.setCargo(Cargo.ALMOXARIFADO);

        String token = serviceA.generateToken(f);
        assertTrue(serviceB.validateAndParse(token).isEmpty());
        assertTrue(serviceA.validateAndParse(token + "x").isEmpty());
        assertTrue(serviceA.validateAndParse("").isEmpty());
    }

    @Test
    void deveRejeitarSegredoJwtCurto() {
        assertThrows(IllegalArgumentException.class, () -> new JwtTokenService("curto", 3600));
    }
}
