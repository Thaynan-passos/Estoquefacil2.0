package com.EstoqueFacil.EstoqueFacil.security;

import com.EstoqueFacil.EstoqueFacil.model.Funcionario;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Emite e valida tokens JWT HMAC-SHA256 sem dependências externas,
 * permitindo failover transparente entre quaisquer dos 3 nós do cluster.
 */
@Service
public class JwtTokenService {

    private static final String HEADER_B64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
    private static final Pattern STRING_CLAIM = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"");
    private static final Pattern NUMBER_CLAIM = Pattern.compile("\"([^\"]+)\"\\s*:\\s*(-?\\d+)");

    private final byte[] secretBytes;
    private final long expirationSeconds;

    @Autowired
    public JwtTokenService(
            @Value("${security.jwt.secret}") String secret,
            @Value("${security.jwt.expiration-seconds:28800}") long expirationSeconds
    ) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("JWT_SECRET deve ser definido.");
        }
        byte[] configuredSecret = secret.trim().getBytes(StandardCharsets.UTF_8);
        if (configuredSecret.length < 32) {
            throw new IllegalArgumentException("JWT_SECRET deve ter pelo menos 32 bytes.");
        }
        this.secretBytes = configuredSecret;
        this.expirationSeconds = Math.max(60L, expirationSeconds);
    }

    public String generateToken(Funcionario funcionario) {
        long now = Instant.now().getEpochSecond();
        long exp = now + expirationSeconds;
        String payloadJson = String.format(
                "{\"sub\":%d,\"cpf\":\"%s\",\"nome\":\"%s\",\"cargo\":\"%s\",\"iat\":%d,\"exp\":%d}",
                funcionario.getIdFuncionario(),
                escapeJson(funcionario.getCpf()),
                escapeJson(funcionario.getNome()),
                escapeJson(funcionario.getCargo().name()),
                now,
                exp
        );
        String payloadB64 = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        String signingInput = HEADER_B64 + "." + payloadB64;
        String signatureB64 = signHmacSha256(signingInput);
        return signingInput + "." + signatureB64;
    }

    public Optional<JwtClaims> validateAndParse(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String[] parts = token.trim().split("\\.");
        if (parts.length != 3) {
            return Optional.empty();
        }
        String signingInput = parts[0] + "." + parts[1];
        String expectedSig = signHmacSha256(signingInput);
        if (!MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                parts[2].getBytes(StandardCharsets.UTF_8))) {
            return Optional.empty();
        }

        try {
            String payloadJson = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
            Map<String, String> strings = new LinkedHashMap<>();
            Matcher sm = STRING_CLAIM.matcher(payloadJson);
            while (sm.find()) {
                strings.put(sm.group(1), unescapeJson(sm.group(2)));
            }

            Map<String, Long> numbers = new LinkedHashMap<>();
            Matcher nm = NUMBER_CLAIM.matcher(payloadJson);
            while (nm.find()) {
                numbers.put(nm.group(1), Long.parseLong(nm.group(2)));
            }

            Long exp = numbers.get("exp");
            Long iat = numbers.get("iat");
            Long sub = numbers.get("sub");
            String cpf = strings.get("cpf");
            String nome = strings.get("nome");
            String cargo = strings.get("cargo");

            if (exp == null || iat == null || sub == null || cpf == null || cargo == null) {
                return Optional.empty();
            }
            if (Instant.now().getEpochSecond() >= exp) {
                return Optional.empty();
            }

            return Optional.of(new JwtClaims(sub.intValue(), cpf, nome == null ? "" : nome, cargo, iat, exp));
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    public long getExpirationSeconds() {
        return expirationSeconds;
    }

    private String signHmacSha256(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
            byte[] sig = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(sig);
        } catch (Exception ex) {
            throw new IllegalStateException("Erro ao assinar token JWT", ex);
        }
    }

    private static String escapeJson(String input) {
        if (input == null) {
            return "";
        }
        return input
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }

    private static String unescapeJson(String input) {
        return input
                .replace("\\n", "\n")
                .replace("\\r", "\r")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }
}
