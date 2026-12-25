package org.sanyuankexie.attendance.common.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

@Service
@Slf4j
public class JwtTokenService {
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String FALLBACK_SALT = ":gcta-attendance-jwt-salt-v1";
    private static final long EXPIRATION_SECONDS = 24L * 60L * 60L;
    private static final String ENCODED_HEADER = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));

    private final ObjectMapper objectMapper;
    private final byte[] signingKey;

    @Autowired
    public JwtTokenService(
            ObjectMapper objectMapper,
            @Value("${attendance.jwt-secret:}") String jwtSecret,
            @Value("${attendance.password:}") String fallbackPassword) {
        this.objectMapper = objectMapper;
        this.signingKey = deriveSigningKey(jwtSecret, fallbackPassword);
    }

    public String generateToken(long userId, int role) {
        long nowSeconds = Instant.now().getEpochSecond();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("sub", Long.toString(userId));
        payload.put("role", role);
        payload.put("iat", nowSeconds);
        payload.put("exp", nowSeconds + EXPIRATION_SECONDS);

        byte[] payloadBytes;
        try {
            payloadBytes = objectMapper.writeValueAsBytes(payload);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to serialize JWT payload", e);
        }

        String encodedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadBytes);
        String signingInput = ENCODED_HEADER + "." + encodedPayload;
        String encodedSignature = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(sign(signingInput));
        return signingInput + "." + encodedSignature;
    }

    public Optional<AdminPrincipal> parseToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3) {
            return Optional.empty();
        }

        try {
            byte[] headerBytes = Base64.getUrlDecoder().decode(parts[0]);
            JsonNode header = objectMapper.readTree(headerBytes);
            if (!"HS256".equals(header.path("alg").asText())) {
                return Optional.empty();
            }

            byte[] providedSignature = Base64.getUrlDecoder().decode(parts[2]);
            byte[] expectedSignature = sign(parts[0] + "." + parts[1]);
            if (!MessageDigest.isEqual(expectedSignature, providedSignature)) {
                return Optional.empty();
            }

            byte[] payloadBytes = Base64.getUrlDecoder().decode(parts[1]);
            JsonNode payload = objectMapper.readTree(payloadBytes);

            JsonNode expNode = payload.get("exp");
            JsonNode subNode = payload.get("sub");
            JsonNode roleNode = payload.get("role");
            if (expNode == null || !expNode.isIntegralNumber()
                    || subNode == null || !subNode.isTextual()
                    || roleNode == null || !roleNode.isIntegralNumber()) {
                return Optional.empty();
            }

            if (expNode.asLong() <= Instant.now().getEpochSecond()) {
                return Optional.empty();
            }

            long userId = Long.parseLong(subNode.asText());
            int role = roleNode.asInt();
            return Optional.of(new AdminPrincipal(userId, role));
        } catch (IllegalArgumentException | IOException e) {
            return Optional.empty();
        }
    }

    private byte[] sign(String signingInput) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(signingKey, HMAC_ALGORITHM));
            return mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256 signature", e);
        }
    }

    private static byte[] deriveSigningKey(String jwtSecret, String fallbackPassword) {
        if (jwtSecret != null && !jwtSecret.isBlank()) {
            return jwtSecret.getBytes(StandardCharsets.UTF_8);
        }
        if (fallbackPassword != null && !fallbackPassword.isBlank()) {
            String seed = fallbackPassword + FALLBACK_SALT;
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                return digest.digest(seed.getBytes(StandardCharsets.UTF_8));
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException("SHA-256 algorithm unavailable", e);
            }
        }
        byte[] randomKey = new byte[32];
        new SecureRandom().nextBytes(randomKey);
        log.warn("Both attendance.jwt-secret and attendance.password are blank; generated an ephemeral random JWT signing key");
        return randomKey;
    }
}
