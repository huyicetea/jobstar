package com.jobstar.auth.security;

import com.jobstar.auth.model.entity.User;
import com.jobstar.common.error.ApiException;
import com.jobstar.common.error.ErrorCode;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

public class JwtService {

    public static final String CLAIM_ROLE = "role";
    public static final String CLAIM_COMPANY_ID = "companyId";

    private final JwtKeyProvider keyProvider;
    private final Duration accessTtl;
    private final Clock clock;

    public JwtService(JwtKeyProvider keyProvider, Duration accessTtl, Clock clock) {
        this.keyProvider = keyProvider;
        this.accessTtl = accessTtl;
        this.clock = clock;
    }

    public IssuedToken issueAccessToken(User user) {
        Instant issuedAt = clock.instant();
        Instant expiresAt = issuedAt.plus(accessTtl);
        String jti = UUID.randomUUID().toString();
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .subject(user.getId().toString())
                .jwtID(jti)
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(expiresAt))
                .claim(CLAIM_ROLE, user.getRole().name());
        if (user.getCompanyId() != null) {
            claims.claim(CLAIM_COMPANY_ID, user.getCompanyId().toString());
        }
        JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID(keyProvider.signingKey().getKeyID())
                .type(JOSEObjectType.JWT)
                .build();
        SignedJWT jwt = new SignedJWT(header, claims.build());
        try {
            jwt.sign(new RSASSASigner(keyProvider.signingKey()));
        } catch (JOSEException e) {
            throw new IllegalStateException("Cannot sign access token", e);
        }
        return new IssuedToken(jwt.serialize(), jti, expiresAt);
    }

    public JWTClaimsSet verify(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.RS256.equals(jwt.getHeader().getAlgorithm())
                    || !jwt.verify(new RSASSAVerifier(keyProvider.signingKey().toRSAPublicKey()))) {
                throw unauthorized();
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            Date expiration = claims.getExpirationTime();
            if (expiration == null || !expiration.toInstant().isAfter(clock.instant())) {
                throw unauthorized();
            }
            return claims;
        } catch (ParseException | JOSEException e) {
            throw unauthorized();
        }
    }

    private ApiException unauthorized() {
        return new ApiException(ErrorCode.UNAUTHORIZED, "Invalid or expired token");
    }

    public record IssuedToken(String value, String jti, Instant expiresAt) {
    }
}
