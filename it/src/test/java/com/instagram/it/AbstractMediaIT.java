package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.instagram.it.SeedUsers.SeedUser;

import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

/** Shared helpers of the media ITs: users, DB and bucket lookups, cleanup after each test. */
abstract class AbstractMediaIT extends AbstractIT {

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected S3Client s3;

    @AfterEach
    void cleanUp() {
        reset.reset();
        assertThat(mediaRows()).as("media rows after reset").isZero();
        assertThat(s3.listObjectsV2(r -> r.bucket(SharedContainers.BUCKET)).contents())
                .as("bucket objects after reset").isEmpty();
    }

    protected MediaFlow flowAs(SeedUser user) {
        return new MediaFlow(client, MediaFlow.login(client, user));
    }

    protected String statusOf(UUID mediaId) {
        return jdbc.queryForObject("SELECT status FROM media WHERE id = ?", String.class, mediaId);
    }

    protected int mediaRows() {
        return jdbc.queryForObject("SELECT count(*) FROM media", Integer.class);
    }

    protected boolean objectExists(String key) {
        try {
            s3.headObject(r -> r.bucket(SharedContainers.BUCKET).key(key));
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        }
    }

    protected byte[] objectBytes(String key) {
        return s3.getObject(r -> r.bucket(SharedContainers.BUCKET).key(key), ResponseTransformer.toBytes())
                .asByteArray();
    }

    protected int renditionCount() {
        return s3.listObjectsV2(r -> r.bucket(SharedContainers.BUCKET).prefix("renditions/")).contents().size();
    }
}
