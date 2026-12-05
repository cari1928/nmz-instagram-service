package com.instagram.it;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.instagram.InstagramApplication;

/**
 * Base class of every integration test: boots the full application on a random port against the
 * {@link SharedContainers}. Liquibase runs with the {@code dev} context, so the seed data is present.
 */
@SpringBootTest(classes = InstagramApplication.class, webEnvironment = WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@ImportTestcontainers(SharedContainers.class)
public abstract class AbstractIT {

    @Autowired
    protected RestTestClient client;

    @Autowired
    protected TestDataReset reset;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected StringRedisTemplate redis;

    @Value("${app.security.jwt.secret}")
    private String jwtSecret;

    protected AuthHelper auth;

    protected FollowHelper follows;

    @BeforeEach
    void initHelpers() {
        auth = new AuthHelper(client, jwtSecret);
        follows = new FollowHelper(auth, jdbc);
    }

    /** Puts Postgres and Redis back to the seed state so tests stay independent. */
    @AfterEach
    void resetData() {
        reset.reset();
    }

    /**
     * Points the app's S3 settings at the LocalStack container.
     *
     * @param registry the registry the test context reads its properties from
     */
    @DynamicPropertySource
    static void s3Properties(DynamicPropertyRegistry registry) {
        registry.add("app.s3.endpoint", () -> SharedContainers.LOCALSTACK.getEndpoint().toString());
        registry.add("app.s3.region", SharedContainers.LOCALSTACK::getRegion);
        registry.add("app.s3.access-key", SharedContainers.LOCALSTACK::getAccessKey);
        registry.add("app.s3.secret-key", SharedContainers.LOCALSTACK::getSecretKey);
        registry.add("app.s3.bucket", () -> SharedContainers.BUCKET);
        // the outbox relay stays on in every IT: poll fast and use small batches so publishing is quick
        registry.add("app.outbox.poll-interval", () -> "PT0.1S");
        registry.add("app.outbox.batch-size", () -> "10");
        registry.add("app.s3.public-base-url",
                () -> SharedContainers.LOCALSTACK.getEndpoint() + "/" + SharedContainers.BUCKET);
    }
}
