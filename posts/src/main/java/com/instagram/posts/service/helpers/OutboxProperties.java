package com.instagram.posts.service.helpers;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the outbox relay ({@code app.outbox.*}).
 *
 * @param pollInterval fixed delay between runs
 * @param batchSize maximum rows per run
 */
@ConfigurationProperties(prefix = "app.outbox")
public record OutboxProperties(Duration pollInterval, int batchSize) {
}
