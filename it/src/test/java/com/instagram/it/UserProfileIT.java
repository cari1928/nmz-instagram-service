package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.jayway.jsonpath.JsonPath;

class UserProfileIT extends AbstractIT {

    private static final String ME = "/v1/users/me";

    @Test
    void meReturnsOwnSeedData() {
        String body = auth.get(ME, auth.login(SeedUsers.ANN)).expectStatus().isOk()
                .returnResult(String.class).getResponseBody();

        assertThat((String) JsonPath.read(body, "$.email")).isEqualTo("ann@example.com");
        assertThat((Integer) JsonPath.read(body, "$.followerCount")).isEqualTo(4);
        assertThat((Integer) JsonPath.read(body, "$.followingCount")).isEqualTo(1);
        assertThat((Object) JsonPath.read(body, "$.avatarUrl")).isNull();
    }

    @Test
    void patchWithOnlyBioChangesOnlyBio() {
        String token = auth.login(SeedUsers.ANN);

        auth.patch(ME, "{\"bio\":\"hello\"}", token).expectStatus().isOk()
                .expectBody().jsonPath("$.bio").isEqualTo("hello").jsonPath("$.fullName").isEqualTo("Ann");

        assertThat(profileRow(SeedUsers.ANN)).containsEntry("bio", "hello").containsEntry("full_name", "Ann");
    }

    @Test
    void emptyStringClearsAndNullLeavesUnchanged() {
        String token = auth.login(SeedUsers.ANN);
        auth.patch(ME, "{\"bio\":\"temp\"}", token).expectStatus().isOk();

        auth.patch(ME, "{\"fullName\":\"\",\"bio\":null}", token).expectStatus().isOk();

        assertThat(profileRow(SeedUsers.ANN)).containsEntry("full_name", null).containsEntry("bio", "temp");
    }

    @Test
    void tooLongFullNameIsABadRequestWithAnErrorsList() {
        String body = auth.patch(ME, "{\"fullName\":\"%s\"}".formatted("x".repeat(101)), auth.login(SeedUsers.ANN))
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .returnResult(String.class).getResponseBody();

        assertThat((List<String>) JsonPath.read(body, "$.errors[*].field")).containsExactly("fullName");
        assertThat(profileRow(SeedUsers.ANN)).containsEntry("full_name", "Ann");
    }

    @Test
    void unknownFieldsAreIgnored() {
        auth.patch(ME, "{\"bio\":\"x\",\"avatarMediaId\":\"%s\",\"username\":\"hacker\"}".formatted(
                SeedUsers.BOB.id()), auth.login(SeedUsers.ANN)).expectStatus().isOk();

        Map<String, Object> row = jdbc.queryForMap("SELECT username, avatar_media_id FROM users WHERE id = ?",
                SeedUsers.ANN.id());
        assertThat(row).containsEntry("username", "ann").containsEntry("avatar_media_id", null);
    }

    @Test
    void publicProfileHasNoEmailAndShowsFollowFlag() {
        String token = auth.login(SeedUsers.ANN);

        String bob = auth.get("/v1/users/" + SeedUsers.BOB.id(), token).expectStatus().isOk()
                .returnResult(String.class).getResponseBody();
        String cara = auth.get("/v1/users/" + SeedUsers.CARA.id(), token).expectStatus().isOk()
                .returnResult(String.class).getResponseBody();

        assertThat(bob).doesNotContain("email");
        assertThat((Boolean) JsonPath.read(bob, "$.isFollowedByMe")).isTrue();
        assertThat((Boolean) JsonPath.read(cara, "$.isFollowedByMe")).isFalse();
    }

    @Test
    void unknownMalformedAndUnauthenticatedProfileRequests() {
        String token = auth.login(SeedUsers.ANN);

        auth.get("/v1/users/00000000-0000-4000-8000-0000000000ff", token).expectStatus().isNotFound()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        auth.get("/v1/users/not-a-uuid", token).expectStatus().isBadRequest();
        auth.get("/v1/users/" + SeedUsers.BOB.id(), null).expectStatus().isUnauthorized();
    }

    private Map<String, Object> profileRow(SeedUsers.SeedUser user) {
        return jdbc.queryForMap("SELECT full_name, bio FROM users WHERE id = ?", user.id());
    }
}
