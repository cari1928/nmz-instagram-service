package com.instagram.media.service.helpers;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MediaUrlBuilderTest {

    @Test
    void joinsBaseAndKeyWithASingleSlash() {
        assertThat(new MediaUrlBuilder("http://localhost:4566/media").url("renditions/a_1080.jpg"))
                .isEqualTo("http://localhost:4566/media/renditions/a_1080.jpg");
    }

    @Test
    void avoidsDoubleSlashes() {
        assertThat(new MediaUrlBuilder("http://localhost:4566/media/").url("/renditions/a_1080.jpg"))
                .isEqualTo("http://localhost:4566/media/renditions/a_1080.jpg");
    }
}
