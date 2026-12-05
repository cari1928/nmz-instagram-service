package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/** Smoke test: the whole app boots against the real backing services and the seed is in place. */
class AppBootsIT extends AbstractIT {

    private static final List<String> TABLES = List.of("users", "follows", "media", "posts", "outbox_events");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private S3Client s3;

    @Autowired
    private S3Presigner presigner;

    @Test
    void healthIsUp() {
        client.get().uri("/actuator/health").exchange()
                .expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
    }

    @Test
    void liquibaseCreatedSchema() {
        Integer applied = jdbc.queryForObject("SELECT count(*) FROM databasechangelog", Integer.class);
        assertThat(applied).isPositive();

        List<String> tables = jdbc.queryForList(
                "SELECT tablename FROM pg_tables WHERE schemaname = 'public'", String.class);
        assertThat(tables).containsAll(TABLES);
    }

    @Test
    void seedUsersAndFollowsArePresent() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM follows", Integer.class)).isEqualTo(6);

        for (SeedUsers.SeedUser u : SeedUsers.ALL) {
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT follower_count, following_count FROM users WHERE id = ?", u.id());
            assertThat(row).as(u.username()).containsEntry("follower_count", u.followerCount())
                    .containsEntry("following_count", u.followingCount());
        }
    }

    @Test
    void kafkaTopicHasThreePartitions() throws Exception {
        try (AdminClient admin = AdminClient.create(
                Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, SharedContainers.KAFKA.getBootstrapServers()))) {
            var description = admin.describeTopics(List.of(SharedContainers.TOPIC))
                    .allTopicNames().get().get(SharedContainers.TOPIC);
            assertThat(description.partitions()).hasSize(3);
        }
    }

    @Test
    void redisReadsAndWrites() {
        redis.opsForValue().set("it:ping", "pong");
        assertThat(redis.opsForValue().get("it:ping")).isEqualTo("pong");
    }

    @Test
    void presignedPutUploadsToBucket() throws Exception {
        String key = "originals/" + UUID.randomUUID() + ".txt";
        var presigned = presigner.presignPutObject(PutObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMinutes(5))
                .putObjectRequest(PutObjectRequest.builder().bucket(SharedContainers.BUCKET).key(key).build())
                .build());

        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(presigned.url().toString()))
                        .PUT(HttpRequest.BodyPublishers.ofString("hello")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        String stored = s3.getObject(b -> b.bucket(SharedContainers.BUCKET).key(key),
                ResponseTransformer.toBytes()).asUtf8String();
        assertThat(stored).isEqualTo("hello");
    }

    @Test
    void resetRestoresSeedState() {
        UUID extra = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, username, email, password_hash) VALUES (?, 'tmp', 'tmp@x.com', 'h')", extra);
        jdbc.update("INSERT INTO follows (follower_id, followee_id) VALUES (?, ?)", extra, SeedUsers.ANN.id());
        jdbc.update("UPDATE users SET follower_count = 99 WHERE id = ?", SeedUsers.ANN.id());
        redis.opsForValue().set("it:throwaway", "x");

        reset.reset();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM users", Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM follows", Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT follower_count FROM users WHERE id = ?", Integer.class,
                SeedUsers.ANN.id())).isEqualTo(SeedUsers.ANN.followerCount());
        assertThat(redis.hasKey("it:throwaway")).isFalse();
    }
}
