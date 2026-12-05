package com.instagram.it;

import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import java.util.function.Consumer;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

import com.instagram.it.SeedUsers.SeedUser;
import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/** Request and token helpers shared by every IT: login, bearer header, JSON calls and hand-built tokens. */
public class AuthHelper {

    private final RestTestClient client;
    private final byte[] secret;

    public AuthHelper(RestTestClient client, String jwtSecret) {
        this.client = client;
        this.secret = jwtSecret.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Logs a seed user in through {@code POST /v1/auth/login}.
     *
     * @param user the seed user (password {@code password123})
     * @return the access token
     */
    public String login(SeedUser user) {
        return loginWith(user.email(), SeedUsers.PASSWORD);
    }

    /**
     * Logs in with arbitrary credentials and expects success.
     *
     * @param email the account email
     * @param password the plain password
     * @return the access token
     */
    public String loginWith(String email, String password) {
        var result = post("/v1/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password))
                .returnResult(String.class);
        if (result.getStatus().value() != 200) {
            throw new AssertionError("Login as %s failed: %s %s".formatted(email, result.getStatus(),
                    result.getResponseBody()));
        }
        return JsonPath.read(result.getResponseBody(), "$.accessToken");
    }

    /**
     * Builds the {@code Authorization} header customizer for {@code .headers(...)}.
     *
     * @param token the access token
     * @return a consumer that adds {@code Authorization: Bearer <token>}
     */
    public Consumer<HttpHeaders> bearer(String token) {
        return headers -> headers.setBearerAuth(token);
    }

    /**
     * Sends a JSON {@code POST} without a token.
     *
     * @param path the request path
     * @param json the raw request body (may be malformed on purpose)
     * @return the response spec
     */
    public ResponseSpec post(String path, String json) {
        return client.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(json).exchange();
    }

    /**
     * Sends a JSON {@code POST} with an optional token.
     *
     * @param path the request path
     * @param json the raw request body
     * @param token the access token, or null for none
     * @return the response spec
     */
    public ResponseSpec post(String path, String json, String token) {
        var request = client.post().uri(path).contentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            request.headers(bearer(token));
        }
        return request.body(json).exchange();
    }

    /**
     * Sends a {@code DELETE}.
     *
     * @param path the request path
     * @param token the access token, or null for none
     * @return the response spec
     */
    public ResponseSpec delete(String path, String token) {
        var request = client.delete().uri(path);
        if (token != null) {
            request.headers(bearer(token));
        }
        return request.exchange();
    }

    /**
     * Sends a JSON {@code PATCH}.
     *
     * @param path the request path
     * @param json the raw request body
     * @param token the access token, or null for none
     * @return the response spec
     */
    public ResponseSpec patch(String path, String json, String token) {
        var request = client.patch().uri(path).contentType(MediaType.APPLICATION_JSON);
        if (token != null) {
            request.headers(bearer(token));
        }
        return request.body(json).exchange();
    }

    /**
     * Sends a {@code GET}.
     *
     * @param path the request path
     * @param token the access token, or null for none
     * @return the response spec
     */
    public ResponseSpec get(String path, String token) {
        var request = client.get().uri(path);
        if (token != null) {
            request.headers(bearer(token));
        }
        return request.exchange();
    }

    /**
     * Builds a correctly signed token whose {@code exp} is in the past.
     *
     * @param userId the {@code sub} claim
     * @param username the {@code username} claim
     * @return the expired token
     */
    public String expiredToken(UUID userId, String username) {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder().subject(userId.toString()).claim("username", username)
                .issueTime(Date.from(now.minusSeconds(7200))).expirationTime(Date.from(now.minusSeconds(3600)))
                .build();
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(secret));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Replaces the payload of a valid token with another one, keeping the original signature.
     *
     * @param token a valid token
     * @return a token whose signature no longer matches
     */
    public String tamperedToken(String token) {
        String[] parts = token.split("\\.");
        String payload = "{\"sub\":\"%s\",\"username\":\"evil\",\"exp\":%d}".formatted(UUID.randomUUID(),
                Instant.now().plusSeconds(3600).getEpochSecond());
        return parts[0] + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + "." + parts[2];
    }

    /**
     * Reads the claims of a token without verifying it.
     *
     * @param token a compact JWT
     * @return its claims
     */
    public JWTClaimsSet claims(String token) {
        try {
            return SignedJWT.parse(token).getJWTClaimsSet();
        } catch (ParseException e) {
            throw new IllegalStateException(e);
        }
    }
}
