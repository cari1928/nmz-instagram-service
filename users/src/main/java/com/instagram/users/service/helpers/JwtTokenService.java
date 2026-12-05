package com.instagram.users.service.helpers;

import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.instagram.common.exception.UnauthorizedException;
import com.instagram.common.security.AuthenticatedUser;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/** Issues and parses HS256 access tokens ({@code sub} = user id, plus {@code username}, {@code iat}, {@code exp}). */
@Component
public class JwtTokenService {

    private final byte[] secret;
    private final Duration ttl;
    private final Clock clock;

    public JwtTokenService(@Value("${app.security.jwt.secret}") String secret,
            @Value("${app.security.jwt.ttl}") Duration ttl, Clock clock) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.ttl = ttl;
        this.clock = clock;
        if (this.secret.length < 32) {
            throw new IllegalArgumentException("app.security.jwt.secret must be at least 32 bytes for HS256");
        }
    }

    /**
     * Issues a token that expires after the configured ttl.
     *
     * @param userId id of the user, stored as {@code sub}
     * @param username username of the user
     * @return the compact serialized JWT
     */
    public String issue(UUID userId, String username) {
        Instant now = clock.instant();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(userId.toString())
                .claim("username", username)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(ttl)))
                .build();
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(secret));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not sign the access token", e);
        }
    }

    /**
     * Verifies signature and expiry and returns the caller.
     *
     * @param token the compact JWT from the {@code Authorization} header
     * @return the user the token was issued for
     * @throws UnauthorizedException if the token is malformed, tampered or expired
     */
    public AuthenticatedUser parse(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(new MACVerifier(secret))) {
                throw new UnauthorizedException("Invalid token");
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            Date expiration = claims.getExpirationTime();
            if (expiration == null || !expiration.toInstant().isAfter(clock.instant())) {
                throw new UnauthorizedException("Token expired");
            }
            return new AuthenticatedUser(UUID.fromString(claims.getSubject()), claims.getStringClaim("username"));
        } catch (ParseException | JOSEException | IllegalArgumentException | NullPointerException e) {
            throw new UnauthorizedException("Invalid token");
        }
    }

    /**
     * Returns the token lifetime.
     *
     * @return the ttl in seconds
     */
    public long ttlSeconds() {
        return ttl.toSeconds();
    }
}
