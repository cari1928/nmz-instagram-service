package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.jayway.jsonpath.JsonPath;

/** {@code GET /v1/users/{id}/posts}: order, keyset paging, filtering, cap and errors. */
class UserPostsIT extends AbstractIT {

    private PostFlow annFlow() {
        return new PostFlow(client, auth, SeedUsers.ANN);
    }

    private static String body(org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec spec, int status) {
        return spec.expectStatus().isEqualTo(status).returnResult(String.class).getResponseBody();
    }

    @Test
    void listsThreePostsNewestFirstWithTheExpectedShape() {
        PostFlow ann = annFlow();
        UUID first = ann.newPost("one");
        UUID second = ann.newPost("two");
        UUID third = ann.newPost("three");

        String body = body(new PostFlow(client, auth, SeedUsers.BOB).list(SeedUsers.ANN.id().toString(), ""), 200);

        List<String> ids = JsonPath.read(body, "$.items[*].postId");
        assertThat(ids).containsExactly(third.toString(), second.toString(), first.toString());
        assertThat((String) JsonPath.read(body, "$.items[0].author.username")).isEqualTo("ann");
        assertThat((String) JsonPath.read(body, "$.items[0].media.1080")).contains("renditions/");
        assertThat((String) JsonPath.read(body, "$.items[0].caption")).isEqualTo("three");
        assertThat((String) JsonPath.read(body, "$.items[0].createdAt")).isNotBlank();
        assertThat(JsonPath.<java.util.Map<String, Object>>read(body, "$.items[0]")).doesNotContainKey("status");
        assertThat((Object) JsonPath.read(body, "$.nextCursor")).isNull();
    }

    @Test
    void walkingWithLimitOneReturnsEachPostOnceEvenWhenANewOneArrives() {
        PostFlow ann = annFlow();
        List<UUID> original = List.of(ann.newPost("1"), ann.newPost("2"), ann.newPost("3"));
        List<String> seen = new ArrayList<>();

        String first = body(ann.list(SeedUsers.ANN.id().toString(), "limit=1"), 200);
        seen.addAll(JsonPath.read(first, "$.items[*].postId"));
        UUID late = ann.newPost("late");
        String cursor = JsonPath.read(first, "$.nextCursor");
        while (cursor != null) {
            String page = body(ann.list(SeedUsers.ANN.id().toString(), "limit=1&cursor=" + cursor), 200);
            seen.addAll(JsonPath.read(page, "$.items[*].postId"));
            cursor = JsonPath.read(page, "$.nextCursor");
        }

        assertThat(seen).doesNotHaveDuplicates().doesNotContain(late.toString());
        assertThat(seen).containsExactly(original.get(2).toString(), original.get(1).toString(),
                original.get(0).toString());
    }

    @Test
    void anAuthorWithoutPostsGetsAnEmptyPage() {
        String body = body(annFlow().list(SeedUsers.EVE.id().toString(), ""), 200);

        assertThat(JsonPath.<List<Object>>read(body, "$.items")).isEmpty();
        assertThat((Object) JsonPath.read(body, "$.nextCursor")).isNull();
    }

    @Test
    void deletedAndProcessingPostsAreNeverListed() {
        PostFlow ann = annFlow();
        UUID visible = ann.newPost("visible");
        UUID deleted = ann.newPost("deleted");
        UUID processing = ann.newPost("processing");
        jdbc.update("UPDATE posts SET status = 'DELETED' WHERE id = ?", deleted);
        jdbc.update("UPDATE posts SET status = 'PROCESSING' WHERE id = ?", processing);

        List<String> ids = JsonPath.read(body(ann.list(SeedUsers.ANN.id().toString(), ""), 200), "$.items[*].postId");

        assertThat(ids).containsExactly(visible.toString());
    }

    @Test
    void postsInTheSameMillisecondAreEachReturnedOnce() {
        UUID a = BulkPosts.insertAt(jdbc, SeedUsers.ANN.id(), "2026-12-05T10:00:02.000100Z", "PUBLISHED");
        UUID b = BulkPosts.insertAt(jdbc, SeedUsers.ANN.id(), "2026-12-05T10:00:02.000900Z", "PUBLISHED");
        List<String> seen = new ArrayList<>();

        String cursor = null;
        do {
            String page = body(annFlow().list(SeedUsers.ANN.id().toString(),
                    "limit=1" + (cursor == null ? "" : "&cursor=" + cursor)), 200);
            seen.addAll(JsonPath.read(page, "$.items[*].postId"));
            cursor = JsonPath.read(page, "$.nextCursor");
        } while (cursor != null);

        assertThat(seen).containsExactlyInAnyOrder(a.toString(), b.toString());
    }

    @Test
    void limitIsCappedAt50() {
        PostFlow ann = annFlow();
        for (int i = 0; i < 3; i++) {
            ann.newPost("api " + i);
        }
        BulkPosts.insert(jdbc, SeedUsers.ANN.id(), 60);

        String first = body(ann.list(SeedUsers.ANN.id().toString(), "limit=500"), 200);
        assertThat(JsonPath.<List<Object>>read(first, "$.items")).hasSize(50);
        String cursor = JsonPath.read(first, "$.nextCursor");
        assertThat(cursor).isNotNull();

        String second = body(ann.list(SeedUsers.ANN.id().toString(), "cursor=" + cursor + "&limit=500"), 200);
        assertThat(JsonPath.<List<Object>>read(second, "$.items")).hasSize(13);
        assertThat((Object) JsonPath.read(second, "$.nextCursor")).isNull();
    }

    @Test
    void errors() {
        PostFlow ann = annFlow();
        String id = SeedUsers.ANN.id().toString();
        String wrongFormat = Base64.getUrlEncoder().withoutPadding().encodeToString("hello".getBytes());

        ann.list(id, "limit=0").expectStatus().isBadRequest();
        ann.list(id, "limit=-1").expectStatus().isBadRequest();
        ann.list(id, "cursor=garbage").expectStatus().isBadRequest();
        ann.list(id, "cursor=" + wrongFormat).expectStatus().isBadRequest();
        ann.list(UUID.randomUUID().toString(), "").expectStatus().isNotFound();
        ann.list("not-a-uuid", "").expectStatus().isBadRequest();
        auth.get("/v1/users/" + id + "/posts", null).expectStatus().isUnauthorized();
    }
}
