package com.instagram.fanout.service.helpers;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the fan-out consumer ({@code app.fanout.*}).
 *
 * @param groupId Kafka consumer group
 * @param concurrency listener threads, one per partition
 * @param feedMaxSize entries kept per feed
 * @param retryBackoff pause between the 3 retries of a failed event
 */
@ConfigurationProperties(prefix = "app.fanout")
public record FanoutProperties(String groupId, int concurrency, int feedMaxSize, Duration retryBackoff) {
}
