package com.instagram.common.utilities;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import com.instagram.common.exception.BadRequestException;

/**
 * Opaque keyset cursor: URL-safe Base64 of {@code epochMs:uuid}. Shared by every paginated endpoint (follows,
 * posts, feed); clients must treat it as a black box.
 *
 * @param epochMs the sort timestamp in epoch milliseconds
 * @param id the id of the last row returned, to break ties
 */
public record PageCursor(long epochMs, UUID id) {

    /**
     * Encodes this cursor for use as a query parameter.
     *
     * @return the opaque cursor string
     */
    public String encode() {
        String raw = epochMs + ":" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Decodes a cursor produced by {@link #encode()}.
     *
     * @param cursor the cursor string from the request
     * @return the decoded cursor
     * @throws BadRequestException if the string is not a valid cursor
     */
    public static PageCursor decode(String cursor) {
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int separator = raw.indexOf(':');
            if (separator < 1) {
                throw new BadRequestException("Invalid cursor");
            }
            return new PageCursor(Long.parseLong(raw.substring(0, separator)),
                    UUID.fromString(raw.substring(separator + 1)));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid cursor");
        }
    }
}
