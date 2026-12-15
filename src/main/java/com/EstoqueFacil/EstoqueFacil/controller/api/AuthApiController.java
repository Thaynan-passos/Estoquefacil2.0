package com.EstoqueFacil.EstoqueFacil.controller.api;

import com.EstoqueFacil.EstoqueFacil.model.Funcionario;
import com.EstoqueFacil.EstoqueFacil.repository.FuncionarioRepository;
import com.EstoqueFacil.EstoqueFacil.security.JwtTokenService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Optional;

/**
 * Endpoints REST stateless de autenticação JWT para o frontend independente.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthApiController {

    private final FuncionarioRepository funcionarioRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;

    public AuthApiController(
            FuncionarioRepository funcionarioRepository,
            PasswordEncoder passwordEncoder,
            JwtTokenService jwtTokenService
    ) {
        this.funcionarioRepository = funcionarioRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenService = jwtTokenService;
    }

    public record LoginRequest(String cpf, String senha) {
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody LoginRequest request) {
        if (request == null || request.cpf() == null || request.senha() == null) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "INVALID_CREDENTIALS", "message", "Informe CPF e senha."));
        }

        String cpfLimpo = request.cpf().replaceAll("\\D", "");
        Optional<Funcionario> funcOpt = funcionarioRepository.findByCpf(cpfLimpo);
        if (funcOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "INVALID_CREDENTIALS", "message", "CPF ou senha inválidos."));
        }

        Funcionario funcionario = funcOpt.get();
        if (!funcionario.isAtivo()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "USER_INACTIVE", "message", "Funcionário desativado."));
        }

        if (!passwordEncoder.matches(request.senha(), funcionario.getSenhaHash())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "INVALID_CREDENTIALS", "message", "CPF ou senha inválidos."));
        }

        String token = jwtTokenService.generateToken(funcionario);
        return ResponseEntity.ok(Map.of(
                "token", token,
                "tokenType", "Bearer",
                "expiresInSeconds", jwtTokenService.getExpirationSeconds(),
                "user", Map.of(
                        "id", funcionario.getIdFuncionario(),
                        "nome", funcionario.getNome(),
                        "cpf", funcionario.getCpf(),
                        "email", funcionario.getEmail(),
                        "cargo", funcionario.getCargo().name()
                )
        ));
    }

    @GetMapping("/me")
    public ResponseEntity<?> me(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "UNAUTHORIZED", "message", "Usuário não autenticado."));
        }
        String cpf = authentication.getName();
        Funcionario funcionario = funcionarioRepository.findByCpf(cpf)
                .orElseThrow(() -> new IllegalArgumentException("Funcionário não encontrado."));

        return ResponseEntity.ok(Map.of(
                "id", funcionario.getIdFuncionario(),
                "nome", funcionario.getNome(),
                "cpf", funcionario.getCpf(),
                "email", funcionario.getEmail(),
                "cargo", funcionario.getCargo().name(),
                "ativo", funcionario.isAtivo()
        ));
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout() {
        return ResponseEntity.ok(Map.of("loggedOut", true));
    }
}
