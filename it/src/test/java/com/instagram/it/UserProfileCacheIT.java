package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.jayway.jsonpath.JsonPath;

class UserProfileCacheIT extends AbstractIT {

    private static final String BOB_KEY = "user:" + SeedUsers.BOB.id();
    private static final String BOB_URL = "/v1/users/" + SeedUsers.BOB.id();

    @Test
    void firstReadCreatesTheKeyWithATtlUpToTenMinutes() {
        assertThat(redis.hasKey(BOB_KEY)).isFalse();

        auth.get(BOB_URL, auth.login(SeedUsers.ANN)).expectStatus().isOk();

        assertThat(redis.hasKey(BOB_KEY)).isTrue();
        assertThat(redis.getExpire(BOB_KEY, TimeUnit.SECONDS)).isBetween(1L, 600L);
    }

    @Test
    void directDatabaseChangeIsHiddenByTheCacheUntilTheKeyIsDeleted() {
        String token = auth.login(SeedUsers.ANN);
        assertThat(fullNameOf(BOB_URL, token)).isEqualTo("Bob");

        jdbc.update("UPDATE users SET full_name = 'Changed' WHERE id = ?", SeedUsers.BOB.id());

        assertThat(fullNameOf(BOB_URL, token)).isEqualTo("Bob");
        redis.delete(BOB_KEY);
        assertThat(fullNameOf(BOB_URL, token)).isEqualTo("Changed");
    }

    @Test
    void patchEvictsTheKeyAndTheNextReadShowsTheNewValue() {
        String annToken = auth.login(SeedUsers.ANN);
        auth.get(BOB_URL, annToken).expectStatus().isOk();
        assertThat(redis.hasKey(BOB_KEY)).isTrue();

        auth.patch("/v1/users/me", "{\"fullName\":\"Bob Builder\"}", auth.login(SeedUsers.BOB))
                .expectStatus().isOk();

        assertThat(redis.hasKey(BOB_KEY)).isFalse();
        assertThat(fullNameOf(BOB_URL, annToken)).isEqualTo("Bob Builder");
    }

    @Test
    void meAlwaysReadsFreshFromPostgres() {
        String token = auth.login(SeedUsers.ANN);
        auth.get("/v1/users/me", token).expectStatus().isOk();

        jdbc.update("UPDATE users SET bio = 'direct' WHERE id = ?", SeedUsers.ANN.id());

        auth.get("/v1/users/me", token).expectStatus().isOk().expectBody().jsonPath("$.bio").isEqualTo("direct");
    }

    @Test
    void followFlagIsComputedPerViewerEvenWhenTheProfileIsCached() {
        String annUrl = "/v1/users/" + SeedUsers.ANN.id();
        String bobToken = auth.login(SeedUsers.BOB);
        String eveToken = auth.login(SeedUsers.EVE);

        boolean seenByBob = followedByMe(annUrl, bobToken);
        assertThat(redis.hasKey("user:" + SeedUsers.ANN.id())).isTrue();
        boolean seenByEve = followedByMe(annUrl, eveToken);

        assertThat(seenByBob).isTrue();
        assertThat(seenByEve).isFalse();
    }

    private String fullNameOf(String url, String token) {
        String body = auth.get(url, token).expectStatus().isOk().returnResult(String.class).getResponseBody();
        return JsonPath.read(body, "$.fullName");
    }

    private boolean followedByMe(String url, String token) {
        String body = auth.get(url, token).expectStatus().isOk().returnResult(String.class).getResponseBody();
        return JsonPath.read(body, "$.isFollowedByMe");
    }
}
