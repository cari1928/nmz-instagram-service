package com.instagram.common.utilities;

import java.util.UUID;

/** Redis key of a user's feed, shared by the fan-out (writes) and the feed read so the two cannot drift apart. */
public final class FeedKeys {

    private FeedKeys() {
    }

    /**
     * Builds the key of a user's feed sorted set.
     *
     * @param userId the feed owner
     * @return {@code feed:{userId}}
     */
    public static String of(UUID userId) {
        return "feed:" + userId;
    }
}
