package com.instagram.media.service.helpers;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Builds public URLs for stored objects; used later by posts and feed. */
@Component
public class MediaUrlBuilder {

    private final String baseUrl;

    public MediaUrlBuilder(@Value("${app.s3.public-base-url:http://localhost:4566/media}") String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    /**
     * Builds the public URL of an object.
     *
     * @param key object key, e.g. {@code renditions/abc_1080.jpg}
     * @return base URL and key joined by a single slash
     */
    public String url(String key) {
        return baseUrl + "/" + (key.startsWith("/") ? key.substring(1) : key);
    }
}
