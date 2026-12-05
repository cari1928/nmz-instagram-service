package com.instagram.it;

import java.util.List;
import java.util.Map;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.localstack.LocalStackContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * Containers shared by every IT class: started once per JVM (singleton pattern) and never stopped
 * explicitly, Testcontainers' reaper removes them when the run ends.
 */
public final class SharedContainers {

    public static final String TOPIC = "post-published";
    public static final String BUCKET = "media";

    @ServiceConnection
    public static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse(ContainerImages.POSTGRES))
                    .withDatabaseName("instagram")
                    .withUsername("instagram")
                    .withPassword("instagram");

    @ServiceConnection(name = "redis")
    public static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse(ContainerImages.REDIS)).withExposedPorts(6379);

    @ServiceConnection
    public static final KafkaContainer KAFKA = new KafkaContainer(DockerImageName.parse(ContainerImages.KAFKA));

    public static final LocalStackContainer LOCALSTACK =
            new LocalStackContainer(DockerImageName.parse(ContainerImages.LOCALSTACK)).withServices("s3");

    private static final String RENDITIONS_POLICY = """
            {
              "Version": "2012-10-17",
              "Statement": [{
                "Sid": "PublicReadRenditions",
                "Effect": "Allow",
                "Principal": "*",
                "Action": "s3:GetObject",
                "Resource": "arn:aws:s3:::media/renditions/*"
              }]
            }""";

    static {
        Startables.deepStart(POSTGRES, REDIS, KAFKA, LOCALSTACK).join();
        createTopic();
        createBucket();
    }

    private SharedContainers() {
    }

    private static void createTopic() {
        try (AdminClient admin = AdminClient.create(
                Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(TOPIC, 3, (short) 1))).all().get();
        } catch (Exception e) {
            throw new IllegalStateException("Could not create Kafka topic " + TOPIC, e);
        }
    }

    private static void createBucket() {
        try (S3Client s3 = S3Client.builder()
                .endpointOverride(LOCALSTACK.getEndpoint())
                .region(Region.of(LOCALSTACK.getRegion()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(LOCALSTACK.getAccessKey(), LOCALSTACK.getSecretKey())))
                .forcePathStyle(true)
                .build()) {
            s3.createBucket(b -> b.bucket(BUCKET));
            s3.putBucketPolicy(b -> b.bucket(BUCKET).policy(RENDITIONS_POLICY));
            s3.putBucketCors(b -> b.bucket(BUCKET).corsConfiguration(c -> c.corsRules(r -> r
                    .allowedOrigins("http://localhost:5173")
                    .allowedMethods("PUT", "GET")
                    .allowedHeaders("*"))));
        }
    }
}
