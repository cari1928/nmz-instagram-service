package com.instagram.users.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;

class RequestValidationTest {

    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();

    @AfterAll
    static void close() {
        FACTORY.close();
    }

    @Test
    void validRegistrationPasses() {
        assertThat(violations(new RegisterRequest("ann.smith_1", "ann@example.com", "secret123"))).isEmpty();
    }

    @Test
    void uppercaseInputIsLowercasedBeforeValidation() {
        RegisterRequest request = new RegisterRequest("ANN", "ANN@Example.com", "secret123");

        assertThat(request.username()).isEqualTo("ann");
        assertThat(request.email()).isEqualTo("ann@example.com");
        assertThat(violations(request)).isEmpty();
    }

    @Test
    void badUsernamesAreRejected() {
        for (String username : new String[] {"ab", "a".repeat(31), "has space", "bad-dash", "emoji😀", null}) {
            assertThat(violations(new RegisterRequest(username, "ann@example.com", "secret123")))
                    .as("username %s", username).isNotEmpty();
        }
    }

    @Test
    void badEmailsAreRejected() {
        for (String email : new String[] {"nope", "a@", "@b.com", "a".repeat(250) + "@example.com", null}) {
            assertThat(violations(new RegisterRequest("ann", email, "secret123"))).as("email %s", email).isNotEmpty();
        }
    }

    @Test
    void shortOrMissingPasswordIsRejected() {
        assertThat(violations(new RegisterRequest("ann", "ann@example.com", "short12"))).isNotEmpty();
        assertThat(violations(new RegisterRequest("ann", "ann@example.com", null))).isNotEmpty();
    }

    @Test
    void passwordOverBcryptLimitIsRejected() {
        assertThat(violations(new RegisterRequest("ann", "ann@example.com", "x".repeat(73)))).isNotEmpty();
    }

    @Test
    void loginRequiresEmailAndPassword() {
        assertThat(violations(new LoginRequest("ann@example.com", "password123"))).isEmpty();
        assertThat(violations(new LoginRequest("not-an-email", "password123"))).isNotEmpty();
        assertThat(violations(new LoginRequest("ann@example.com", ""))).isNotEmpty();
    }

    @Test
    void updateProfileAcceptsLimitsAndRejectsLongerValues() {
        assertThat(violations(new UpdateProfileRequest("x".repeat(100), "y".repeat(150)))).isEmpty();
        assertThat(violations(new UpdateProfileRequest(null, null))).isEmpty();
        assertThat(violations(new UpdateProfileRequest("x".repeat(101), null))).hasSize(1);
        assertThat(violations(new UpdateProfileRequest(null, "y".repeat(151)))).hasSize(1);
    }

    private static <T> Set<ConstraintViolation<T>> violations(T request) {
        return FACTORY.getValidator().validate(request);
    }
}
