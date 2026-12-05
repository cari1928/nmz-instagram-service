package com.instagram.feed.service.helpers;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the feed read ({@code app.feed.*}).
 *
 * @param maxScan most feed entries examined per request
 */
@ConfigurationProperties(prefix = "app.feed")
public record FeedProperties(int maxScan) {
}
