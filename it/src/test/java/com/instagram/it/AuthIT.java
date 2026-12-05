package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.jayway.jsonpath.JsonPath;

class AuthIT extends AbstractIT {

    private static final String REGISTER = "/v1/auth/register";
    private static final String LOGIN = "/v1/auth/login";

    @Test
    void registerCreatesTheUserWithNormalizedValues() {
        String response = auth.post(REGISTER, register("Zed.One", "Zed@Example.COM", "secret123"))
                .expectStatus().isCreated()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .returnResult(String.class).getResponseBody();

        assertThat((String) JsonPath.read(response, "$.username")).isEqualTo("zed.one");
        Map<String, Object> row = jdbc.queryForMap(
                "SELECT username, email, password_hash, follower_count, following_count, is_celebrity "
                        + "FROM users WHERE id = ?::uuid", (String) JsonPath.read(response, "$.userId"));
        assertThat(row).containsEntry("username", "zed.one").containsEntry("email", "zed@example.com")
                .containsEntry("follower_count", 0).containsEntry("following_count", 0)
                .containsEntry("is_celebrity", false);
        assertThat((String) row.get("password_hash")).startsWith("$2").isNotEqualTo("secret123");
    }

    @Test
    void registeredUserCanLogInWithTheChosenPassword() throws Exception {
        auth.post(REGISTER, register("zed", "zed@example.com", "my-own-pass")).expectStatus().isCreated();

        String token = auth.loginWith("ZED@example.com", "my-own-pass");

        assertThat(auth.claims(token).getStringClaim("username")).isEqualTo("zed");
    }

    @Test
    void duplicateUsernameEmailAndCaseVariantAreConflicts() {
        auth.post(REGISTER, register("zed", "zed@example.com", "secret123")).expectStatus().isCreated();

        assertConflict(register("zed", "other@example.com", "secret123"));
        assertConflict(register("other", "zed@example.com", "secret123"));
        assertConflict(register("Ann", "fresh@example.com", "secret123"));
    }

    @Test
    void invalidBodiesAreBadRequestsWithAnErrorsList() {
        String body = auth.post(REGISTER, register("a!", "not-an-email", "short12"))
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .returnResult(String.class).getResponseBody();

        assertThat((List<String>) JsonPath.read(body, "$.errors[*].field"))
                .containsExactlyInAnyOrder("username", "email", "password");
    }

    @Test
    void malformedJsonIsABadRequest() {
        auth.post(REGISTER, "{nope").expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void loginAsSeedUserReturnsATokenForAboutAnHour() {
        String body = auth.post(LOGIN, login(SeedUsers.ANN.email(), "password123")).expectStatus().isOk()
                .returnResult(String.class).getResponseBody();

        assertThat((Integer) JsonPath.read(body, "$.expiresIn")).isEqualTo(3600);
        var claims = auth.claims(JsonPath.read(body, "$.accessToken"));
        assertThat(claims.getSubject()).isEqualTo(SeedUsers.ANN.id().toString());
        assertThat(claims.getExpirationTime().toInstant())
                .isBetween(Instant.now().plus(Duration.ofMinutes(59)), Instant.now().plus(Duration.ofMinutes(61)));
    }

    @Test
    void wrongPasswordAndUnknownEmailGiveIdentical401Bodies() {
        String wrongPassword = auth.post(LOGIN, login(SeedUsers.ANN.email(), "nope-nope")).expectStatus()
                .isUnauthorized().expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .returnResult(String.class).getResponseBody();
        String unknownEmail = auth.post(LOGIN, login("ghost@example.com", "password123")).expectStatus()
                .isUnauthorized().returnResult(String.class).getResponseBody();

        assertThat(wrongPassword).isEqualTo(unknownEmail);
    }

    @Test
    void protectedEndpointWithoutTokenIs401ProblemJson() {
        auth.get("/v1/users/me", null).expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void garbageTamperedAndExpiredTokensAreRejected() {
        String valid = auth.login(SeedUsers.ANN);

        auth.get("/v1/users/me", "abc.def.ghi").expectStatus().isUnauthorized();
        auth.get("/v1/users/me", auth.tamperedToken(valid)).expectStatus().isUnauthorized();
        auth.get("/v1/users/me", auth.expiredToken(SeedUsers.ANN.id(), "ann")).expectStatus().isUnauthorized();
    }

    @Test
    void validTokenPassesTheSecurityLayer() {
        auth.get("/v1/users/me", auth.login(SeedUsers.ANN)).expectStatus().isOk();
    }

    @Test
    void healthIsPublic() {
        auth.get("/actuator/health", null).expectStatus().isOk();
    }

    private void assertConflict(String body) {
        auth.post(REGISTER, body).expectStatus().isEqualTo(409)
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }

    private static String register(String username, String email, String password) {
        return "{\"username\":\"%s\",\"email\":\"%s\",\"password\":\"%s\"}".formatted(username, email, password);
    }

    private static String login(String email, String password) {
        return "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
    }
}
