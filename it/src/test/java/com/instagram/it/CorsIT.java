package com.instagram.it;

import org.junit.jupiter.api.Test;

/** CORS preflight handling for browser calls to {@code /v1/**}. */
class CorsIT extends AbstractIT {

    private static final String FE_ORIGIN = "http://localhost:5173";

    @Test
    void preflightFromTheFrontEndOriginPassesWithoutAToken() {
        client.options().uri("/v1/feed")
                .header("Origin", FE_ORIGIN)
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "authorization")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("Access-Control-Allow-Origin", FE_ORIGIN)
                .expectHeader().value("Access-Control-Allow-Headers", v -> org.assertj.core.api.Assertions
                        .assertThat(v.toLowerCase()).contains("authorization"));
    }

    @Test
    void preflightForAllowedWriteMethodsAndIdempotencyKeyPasses() {
        client.options().uri("/v1/posts")
                .header("Origin", FE_ORIGIN)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "authorization,content-type,idempotency-key")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals("Access-Control-Allow-Origin", FE_ORIGIN);
    }

    @Test
    void preflightFromAnotherOriginIsRejected() {
        client.options().uri("/v1/feed")
                .header("Origin", "http://evil.example.com")
                .header("Access-Control-Request-Method", "GET")
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().doesNotExist("Access-Control-Allow-Origin");
    }

    @Test
    void aRealRequestWithoutATokenStillGetsUnauthorized() {
        client.get().uri("/v1/feed").header("Origin", FE_ORIGIN).exchange()
                .expectStatus().isUnauthorized();
    }
}
