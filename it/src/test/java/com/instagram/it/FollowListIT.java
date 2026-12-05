package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

import com.instagram.it.FollowHelper.FollowPage;
import com.jayway.jsonpath.JsonPath;

class FollowListIT extends AbstractIT {

    /** Runs before {@code AbstractIT.resetData} (subclass {@code @AfterEach} methods run first). */
    @AfterEach
    void countersMatchTheFollowRows() {
        follows.assertCountersMatchFollows();
    }

    @Test
    void listsHaveTheExpectedContents() {
        String token = auth.login(SeedUsers.EVE);

        String annFollowers = follows.followers(token, SeedUsers.ANN.id(), null, null).expectStatus().isOk()
                .returnResult(String.class).getResponseBody();
        FollowPage followers = follows.page(follows.followers(token, SeedUsers.ANN.id(), null, null));

        assertThat(followers.usernames()).containsExactlyInAnyOrder("bob", "cara", "dan", "finn");
        assertThat(followers.nextCursor()).isNull();
        assertThat((List<Object>) JsonPath.read(annFollowers, "$.users[*].avatarUrl")).containsOnlyNulls();
        assertThat((List<String>) JsonPath.read(annFollowers, "$.users[*].id"))
                .containsExactlyInAnyOrder(SeedUsers.BOB.id().toString(), SeedUsers.CARA.id().toString(),
                        SeedUsers.DAN.id().toString(), SeedUsers.FINN.id().toString());
        assertThat(follows.page(follows.following(token, SeedUsers.BOB.id(), null, null)).usernames())
                .containsExactlyInAnyOrder("ann", "cara");
        assertThat(follows.page(follows.following(token, SeedUsers.EVE.id(), null, null)).usernames()).isEmpty();
    }

    @Test
    void newestFollowComesFirst() throws InterruptedException {
        String eve = auth.login(SeedUsers.EVE);
        for (var target : List.of(SeedUsers.CARA, SeedUsers.BOB, SeedUsers.ANN)) {
            follows.follow(eve, target.id()).expectStatus().isOk();
            Thread.sleep(25); // keep the follows in different milliseconds
        }

        assertThat(follows.page(follows.following(eve, SeedUsers.EVE.id(), null, null)).usernames())
                .containsExactly("ann", "bob", "cara");
    }

    @Test
    void pagingWithLimitTwoWalksAllFollowersOnce() {
        String token = auth.login(SeedUsers.EVE);

        List<List<String>> pages = walk(token, SeedUsers.ANN.id(), 2, follows::followers);

        assertThat(pages).hasSize(2).allSatisfy(page -> assertThat(page).hasSize(2));
        assertThat(pages.stream().flatMap(List::stream)).containsExactlyInAnyOrder("bob", "cara", "dan", "finn");
    }

    @Test
    void pagingWithLimitOneBreaksTiesOnUserId() {
        String token = auth.login(SeedUsers.EVE);

        List<List<String>> pages = walk(token, SeedUsers.ANN.id(), 1, follows::followers);

        assertThat(pages).hasSize(4);
        assertThat(pages.stream().flatMap(List::stream)).containsExactlyInAnyOrder("bob", "cara", "dan", "finn");
    }

    @Test
    void aFollowBetweenPagesNeitherDuplicatesNorDropsAnyone() {
        String eve = auth.login(SeedUsers.EVE);
        FollowPage first = follows.page(follows.followers(eve, SeedUsers.ANN.id(), 2, null));

        follows.follow(eve, SeedUsers.ANN.id()).expectStatus().isOk();
        FollowPage second = follows.page(follows.followers(eve, SeedUsers.ANN.id(), 2, first.nextCursor()));

        List<String> union = new ArrayList<>(first.usernames());
        union.addAll(second.usernames());
        assertThat(union).containsExactlyInAnyOrder("bob", "cara", "dan", "finn").doesNotHaveDuplicates();
        assertThat(second.usernames()).doesNotContain("eve");
    }

    @Test
    void followsInTheSameMillisecondButDifferentMicrosecondsAreReturnedOnce() {
        jdbc.update("INSERT INTO follows (follower_id, followee_id, created_at) VALUES (?, ?, '2026-01-01 00:00:00.123100+00')",
                SeedUsers.FINN.id(), SeedUsers.EVE.id());
        jdbc.update("INSERT INTO follows (follower_id, followee_id, created_at) VALUES (?, ?, '2026-01-01 00:00:00.123900+00')",
                SeedUsers.DAN.id(), SeedUsers.EVE.id());
        follows.recomputeCounters();

        List<List<String>> pages = walk(auth.login(SeedUsers.ANN), SeedUsers.EVE.id(), 1, follows::followers);

        assertThat(pages).hasSize(2);
        assertThat(pages.stream().flatMap(List::stream)).containsExactlyInAnyOrder("dan", "finn");
    }

    @Test
    void limitIsCappedAt50AndTheRestComesOnTheNextPage() {
        new BulkFollowers(jdbc).addFollowers(SeedUsers.ANN.id(), 60);
        String token = auth.login(SeedUsers.EVE);

        FollowPage first = follows.page(follows.followers(token, SeedUsers.ANN.id(), 500, null));
        FollowPage second = follows.page(follows.followers(token, SeedUsers.ANN.id(), null, first.nextCursor()));

        assertThat(first.usernames()).hasSize(50);
        assertThat(first.nextCursor()).isNotNull();
        assertThat(second.usernames()).hasSize(14);
        assertThat(second.nextCursor()).isNull();
        assertThat(jdbc.queryForObject("SELECT follower_count FROM users WHERE id = ?", Integer.class,
                SeedUsers.ANN.id())).isEqualTo(64);
    }

    @Test
    void invalidRequestsAreProblemJson() {
        String token = auth.login(SeedUsers.EVE);
        UUID ann = SeedUsers.ANN.id();
        String wrongFormat = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("not-a-cursor".getBytes(StandardCharsets.UTF_8));

        for (ResponseSpec bad : List.of(follows.followers(token, ann, 0, null), follows.followers(token, ann, -1, null),
                follows.following(token, ann, 0, null), follows.followers(token, ann, null, "garbage!!"),
                follows.followers(token, ann, null, wrongFormat))) {
            bad.expectStatus().isBadRequest().expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        }
        UUID ghost = UUID.fromString("00000000-0000-4000-8000-0000000000ff");
        follows.followers(token, ghost, null, null).expectStatus().isNotFound()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        follows.following(token, ghost, null, null).expectStatus().isNotFound();
        auth.get("/v1/users/not-a-uuid/followers", token).expectStatus().isBadRequest();
        auth.get("/v1/users/" + ann + "/followers", null).expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        auth.get("/v1/users/" + ann + "/following", null).expectStatus().isUnauthorized();
    }

    private List<List<String>> walk(String token, UUID userId, int limit, ListCall call) {
        List<List<String>> pages = new ArrayList<>();
        String cursor = null;
        do {
            FollowPage page = follows.page(call.apply(token, userId, limit, cursor));
            pages.add(page.usernames());
            cursor = page.nextCursor();
        } while (cursor != null && pages.size() < 100);
        return pages;
    }

    @FunctionalInterface
    private interface ListCall {
        ResponseSpec apply(String token, UUID userId, Integer limit, String cursor);
    }
}
