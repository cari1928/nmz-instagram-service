package com.instagram.it;

/**
 * Image tags used by the ITs. Keep them equal to the ones pinned in {@code docker-compose.yml}
 * so local runs and tests exercise the same versions.
 */
public final class ContainerImages {

    public static final String POSTGRES = "postgres:17.5";
    public static final String REDIS = "redis:7.4.4";
    public static final String KAFKA = "apache/kafka:3.9.1";
    public static final String LOCALSTACK = "localstack/localstack:4.9.2";

    private ContainerImages() {
    }
}
