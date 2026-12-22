package com.jobstar.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobstar.auth.model.entity.User;
import com.jobstar.auth.model.enums.Role;
import com.jobstar.common.error.ApiException;
import com.jobstar.common.error.ErrorCode;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-09T10:00:00Z");

    private static RSAKey key;

    @BeforeAll
    static void generateKey() throws Exception {
        key = new RSAKeyGenerator(2048).keyIDFromThumbprint(true).generate();
    }

    private JwtService serviceAt(Instant instant, RSAKey signingKey) {
        return new JwtService(new JwtKeyProvider(signingKey), Duration.ofMinutes(15), Clock.fixed(instant, ZoneOffset.UTC));
    }

    private User user(Role role, UUID companyId) {
        User user = new User();
        user.setRole(role);
        user.setCompanyId(companyId);
        return user;
    }

    @Test
    void issuedTokenCarriesSubjectRoleAndJti() {
        User user = user(Role.USER, null);
        JwtService service = serviceAt(NOW, key);

        JwtService.IssuedToken token = service.issueAccessToken(user);
        JWTClaimsSet claims = service.verify(token.value());

        assertThat(claims.getSubject()).isEqualTo(user.getId().toString());
        assertThat(claims.getClaim(JwtService.CLAIM_ROLE)).isEqualTo("USER");
        assertThat(claims.getClaim(JwtService.CLAIM_COMPANY_ID)).isNull();
        assertThat(claims.getJWTID()).isEqualTo(token.jti());
        assertThat(token.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(15)));
    }

    @Test
    void hrTokenCarriesCompanyId() {
        UUID companyId = UUID.randomUUID();
        JwtService service = serviceAt(NOW, key);

        JWTClaimsSet claims = service.verify(service.issueAccessToken(user(Role.HR, companyId)).value());

        assertThat(claims.getClaim(JwtService.CLAIM_COMPANY_ID)).isEqualTo(companyId.toString());
    }

    @Test
    void eachTokenGetsDistinctJti() {
        JwtService service = serviceAt(NOW, key);
        User user = user(Role.USER, null);

        assertThat(service.issueAccessToken(user).jti()).isNotEqualTo(service.issueAccessToken(user).jti());
    }

    @Test
    void expiredTokenIsRejected() {
        String token = serviceAt(NOW, key).issueAccessToken(user(Role.USER, null)).value();
        JwtService later = serviceAt(NOW.plus(Duration.ofMinutes(15)), key);

        assertThatThrownBy(() -> later.verify(token))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code())
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void tokenSignedByAnotherKeyIsRejected() throws Exception {
        RSAKey otherKey = new RSAKeyGenerator(2048).keyIDFromThumbprint(true).generate();
        String forged = serviceAt(NOW, otherKey).issueAccessToken(user(Role.ADMIN, null)).value();

        assertThatThrownBy(() -> serviceAt(NOW, key).verify(forged)).isInstanceOf(ApiException.class);
    }

    @Test
    void tamperedPayloadIsRejected() {
        JwtService service = serviceAt(NOW, key);
        String[] parts = service.issueAccessToken(user(Role.USER, null)).value().split("\\.");
        String forgedPayload = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"sub\":\"x\",\"role\":\"ADMIN\",\"exp\":9999999999}".getBytes());

        assertThatThrownBy(() -> service.verify(parts[0] + "." + forgedPayload + "." + parts[2]))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void garbageIsRejected() {
        assertThatThrownBy(() -> serviceAt(NOW, key).verify("not-a-jwt")).isInstanceOf(ApiException.class);
    }

    @Test
    void keyProviderRejectsPublicOnlyKey() {
        RSAKey publicOnly = key.toPublicJWK();

        assertThatThrownBy(() -> new JwtKeyProvider(publicOnly)).isInstanceOf(IllegalArgumentException.class);
    }
}
