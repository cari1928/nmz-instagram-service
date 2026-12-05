package com.instagram.common.utilities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.instagram.common.exception.BadRequestException;

class PageCursorTest {

    @Test
    void roundTrips() {
        PageCursor cursor = new PageCursor(1796481969123L, UUID.randomUUID());

        assertThat(PageCursor.decode(cursor.encode())).isEqualTo(cursor);
    }

    @Test
    void encodedFormIsUrlSafeBase64OfEpochMsColonId() {
        UUID id = UUID.fromString("00000000-0000-4000-8000-000000000001");

        String encoded = new PageCursor(42L, id).encode();

        assertThat(encoded).matches("[A-Za-z0-9_-]+");
        assertThat(new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8))
                .isEqualTo("42:" + id);
    }

    @Test
    void garbageWrongFormatAndNonUuidAreBadRequests() {
        String noSeparator = b64("12345");
        String notANumber = b64("abc:" + UUID.randomUUID());
        String notAUuid = b64("123:not-a-uuid");

        for (String bad : new String[] {"!!!not base64!!!", "", noSeparator, notANumber, notAUuid, b64(":" + UUID.randomUUID())}) {
            assertThatThrownBy(() -> PageCursor.decode(bad)).as(bad).isInstanceOf(BadRequestException.class);
        }
    }

    private static String b64(String raw) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
}
