package com.instagram.users.service.helpers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.instagram.common.exception.UnauthorizedException;
import com.instagram.common.security.AuthenticatedUser;

class JwtTokenServiceTest {

    private static final String SECRET = "unit-test-secret-with-at-least-32-bytes!!";
    private static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

    private final UUID userId = UUID.randomUUID();

    @Test
    void issuedTokenParsesBackToTheSameUser() {
        JwtTokenService service = service(SECRET, NOW);

        AuthenticatedUser user = service.parse(service.issue(userId, "ann"));

        assertThat(user).isEqualTo(new AuthenticatedUser(userId, "ann"));
    }

    @Test
    void ttlIsReportedInSeconds() {
        assertThat(service(SECRET, NOW).ttlSeconds()).isEqualTo(3600);
    }

    @Test
    void expiredTokenIsRejected() {
        String token = service(SECRET, NOW).issue(userId, "ann");

        JwtTokenService later = service(SECRET, NOW.plus(Duration.ofHours(1)).plusSeconds(1));

        assertThatThrownBy(() -> later.parse(token)).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void tamperedTokenIsRejected() {
        JwtTokenService service = service(SECRET, NOW);
        String token = service.issue(userId, "ann");
        String[] parts = token.split("\\.");
        String forgedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"sub\":\"%s\",\"username\":\"evil\",\"exp\":%d}".formatted(userId, NOW.plusSeconds(3600).getEpochSecond())
                        .getBytes());

        assertThatThrownBy(() -> service.parse(parts[0] + "." + forgedPayload + "." + parts[2]))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void tokenSignedWithAnotherSecretIsRejected() {
        String token = service("another-secret-with-at-least-32-bytes!!!", NOW).issue(userId, "ann");

        assertThatThrownBy(() -> service(SECRET, NOW).parse(token)).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void garbageIsRejected() {
        assertThatThrownBy(() -> service(SECRET, NOW).parse("not-a-jwt")).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void shortSecretIsRejectedAtStartup() {
        assertThatThrownBy(() -> service("too-short", NOW)).isInstanceOf(IllegalArgumentException.class);
    }

    private static JwtTokenService service(String secret, Instant now) {
        return new JwtTokenService(secret, Duration.ofHours(1), Clock.fixed(now, ZoneOffset.UTC));
    }
}
