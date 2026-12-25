package org.sanyuankexie.attendance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.sanyuankexie.attendance.common.security.AdminPrincipal;
import org.sanyuankexie.attendance.common.security.JwtTokenService;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class JwtTokenServiceTest {

    private static final String SECRET = "unit-test-secret-key-32-bytes-minimum";
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final JwtTokenService jwtTokenService = new JwtTokenService(objectMapper, SECRET, "fallback-pass");

    @Test
    void generateAndParseValidTokenReturnsPrincipal() {
        String token = jwtTokenService.generateToken(2022000001L, 2);

        assertThat(token).isNotBlank();
        assertThat(token.split("\\.")).hasSize(3);

        Optional<AdminPrincipal> parsed = jwtTokenService.parseToken(token);
        assertThat(parsed).isPresent();
        assertThat(parsed.get().userId()).isEqualTo(2022000001L);
        assertThat(parsed.get().role()).isEqualTo(2);
    }

    @Test
    void rejectsTamperedSignature() {
        String token = jwtTokenService.generateToken(2022000001L, 2);
        String[] parts = token.split("\\.");
        char flipped = parts[2].charAt(0) == 'a' ? 'b' : 'a';
        String tampered = parts[0] + "." + parts[1] + "." + flipped + parts[2].substring(1);

        assertThat(jwtTokenService.parseToken(tampered)).isEmpty();
    }

    @Test
    void rejectsTamperedPayload() throws Exception {
        String token = jwtTokenService.generateToken(2022000001L, 0);
        String[] parts = token.split("\\.");

        ObjectNode forgedPayload = objectMapper.createObjectNode();
        forgedPayload.put("sub", "2022000001");
        forgedPayload.put("role", 1);
        forgedPayload.put("iat", Instant.now().getEpochSecond());
        forgedPayload.put("exp", Instant.now().getEpochSecond() + 3600);
        String encodedForged = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(objectMapper.writeValueAsBytes(forgedPayload));

        String tampered = parts[0] + "." + encodedForged + "." + parts[2];
        assertThat(jwtTokenService.parseToken(tampered)).isEmpty();
    }

    @Test
    void rejectsTokenSignedWithDifferentSecret() {
        JwtTokenService otherService = new JwtTokenService(objectMapper, "different-secret-key-value", "");
        String foreignToken = otherService.generateToken(2022000001L, 2);

        assertThat(jwtTokenService.parseToken(foreignToken)).isEmpty();
    }

    @Test
    void rejectsMalformedTokens() {
        assertThat(jwtTokenService.parseToken(null)).isEmpty();
        assertThat(jwtTokenService.parseToken("")).isEmpty();
        assertThat(jwtTokenService.parseToken("   ")).isEmpty();
        assertThat(jwtTokenService.parseToken("not-a-jwt")).isEmpty();
        assertThat(jwtTokenService.parseToken("a.b")).isEmpty();
        assertThat(jwtTokenService.parseToken("a.b.c.d")).isEmpty();
        assertThat(jwtTokenService.parseToken("!!!.@@@.###")).isEmpty();

        String noneHeader = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"sub\":\"1\",\"role\":1,\"exp\":9999999999}".getBytes(StandardCharsets.UTF_8));
        assertThat(jwtTokenService.parseToken(noneHeader + "." + payload + ".")).isEmpty();
    }

    @Test
    void rejectsExpiredTokenEvenWithValidSignature() throws Exception {
        String header = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));

        long pastExp = Instant.now().getEpochSecond() - 60;
        ObjectNode payloadNode = objectMapper.createObjectNode();
        payloadNode.put("sub", "2022000001");
        payloadNode.put("role", 2);
        payloadNode.put("iat", pastExp - 3600);
        payloadNode.put("exp", pastExp);
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(objectMapper.writeValueAsBytes(payloadNode));

        String signingInput = header + "." + payload;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(signingInput.getBytes(StandardCharsets.UTF_8)));

        String expiredToken = signingInput + "." + signature;
        assertThat(jwtTokenService.parseToken(expiredToken)).isEmpty();
    }

    @Test
    void derivesFallbackSigningKeyWhenJwtSecretIsBlank() {
        JwtTokenService fallbackService = new JwtTokenService(objectMapper, "   ", "my-admin-pass");
        String token = fallbackService.generateToken(2022999999L, 1);

        Optional<AdminPrincipal> parsed = fallbackService.parseToken(token);
        assertThat(parsed).isPresent();
        assertThat(parsed.get().userId()).isEqualTo(2022999999L);
        assertThat(parsed.get().role()).isEqualTo(1);
    }

    @Test
    void generatesDistinctRandomSigningKeysWhenBothSecretAndPasswordAreBlank() {
        JwtTokenService instanceA = new JwtTokenService(objectMapper, "", "");
        JwtTokenService instanceB = new JwtTokenService(objectMapper, "   ", "   ");

        String tokenA = instanceA.generateToken(2022000001L, 2);
        assertThat(instanceA.parseToken(tokenA)).isPresent();
        assertThat(instanceB.parseToken(tokenA)).isEmpty();
    }
}
