package com.instagram.it;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.testcontainers.context.ImportTestcontainers;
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
        registry.add("app.s3.public-base-url",
                () -> SharedContainers.LOCALSTACK.getEndpoint() + "/" + SharedContainers.BUCKET);
    }
}
