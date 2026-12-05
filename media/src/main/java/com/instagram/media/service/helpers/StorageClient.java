package com.instagram.media.service.helpers;

import java.time.Duration;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;

/** Thin wrapper over the S3 client and presigner for the media bucket. */
@Component
public class StorageClient {

    private final S3Client s3;
    private final S3Presigner presigner;
    private final String bucket;

    public StorageClient(S3Client s3, S3Presigner presigner, @Value("${app.s3.bucket}") String bucket) {
        this.s3 = s3;
        this.presigner = presigner;
        this.bucket = bucket;
    }

    /**
     * Pre-signs a PUT bound to the exact content type and length.
     *
     * @param key object key
     * @param contentType required {@code Content-Type} header
     * @param sizeBytes required {@code Content-Length} header
     * @param ttl how long the URL stays valid
     * @return the signed URL and its expiry
     */
    public PresignedUpload presignPut(String key, String contentType, long sizeBytes, Duration ttl) {
        PutObjectRequest put = PutObjectRequest.builder()
                .bucket(bucket).key(key).contentType(contentType).contentLength(sizeBytes).build();
        PresignedPutObjectRequest signed = presigner.presignPutObject(r -> r.signatureDuration(ttl).putObjectRequest(put));
        return new PresignedUpload(signed.url().toString(), signed.expiration());
    }

    /**
     * Looks up the size of an object.
     *
     * @param key object key
     * @return the size in bytes, or empty if the object does not exist
     */
    public Optional<Long> sizeOf(String key) {
        try {
            return Optional.of(s3.headObject(r -> r.bucket(bucket).key(key)).contentLength());
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    /**
     * Reads a whole object into memory.
     *
     * @param key object key
     * @return the object bytes
     */
    public byte[] get(String key) {
        return s3.getObjectAsBytes(r -> r.bucket(bucket).key(key)).asByteArray();
    }

    /**
     * Stores an object.
     *
     * @param key object key
     * @param bytes the content
     * @param contentType the stored {@code Content-Type}
     */
    public void put(String key, byte[] bytes, String contentType) {
        s3.putObject(r -> r.bucket(bucket).key(key).contentType(contentType), RequestBody.fromBytes(bytes));
    }
}
