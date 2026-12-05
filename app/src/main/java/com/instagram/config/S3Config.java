package com.instagram.config;

import java.net.URI;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@Configuration
@EnableConfigurationProperties(S3Properties.class)
public class S3Config {

    /**
     * Creates the S3 client pointed at the configured endpoint (LocalStack locally, real S3 elsewhere),
     * using path-style access when enabled.
     *
     * @param props the {@code app.s3.*} settings
     * @return the configured {@link S3Client}
     */
    @Bean
    public S3Client s3Client(S3Properties props) {
        return S3Client.builder()
                .endpointOverride(URI.create(props.endpoint()))
                .region(Region.of(props.region()))
                .credentialsProvider(credentials(props))
                .serviceConfiguration(s3Configuration(props))
                .build();
    }

    /**
     * Creates the presigner used to hand out pre-signed upload URLs, configured like the S3 client.
     *
     * @param props the {@code app.s3.*} settings
     * @return the configured {@link S3Presigner}
     */
    @Bean
    public S3Presigner s3Presigner(S3Properties props) {
        return S3Presigner.builder()
                .endpointOverride(URI.create(props.endpoint()))
                .region(Region.of(props.region()))
                .credentialsProvider(credentials(props))
                .serviceConfiguration(s3Configuration(props))
                .build();
    }

    private static StaticCredentialsProvider credentials(S3Properties props) {
        return StaticCredentialsProvider.create(AwsBasicCredentials.create(props.accessKey(), props.secretKey()));
    }

    private static S3Configuration s3Configuration(S3Properties props) {
        return S3Configuration.builder().pathStyleAccessEnabled(props.pathStyleAccess()).build();
    }
}
