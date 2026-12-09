package com.instagram.common.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.ServletWebRequest;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final ServletWebRequest request = new ServletWebRequest(new MockHttpServletRequest("GET", "/v1/things/1"));

    @Test
    void notFoundMapsTo404() {
        assertProblem(handler.handleNotFound(new NotFoundException("User missing"), request),
                HttpStatus.NOT_FOUND, "User missing");
    }

    @Test
    void conflictMapsTo409() {
        assertProblem(handler.handleConflict(new ConflictException("Taken"), request), HttpStatus.CONFLICT, "Taken");
    }

    @Test
    void badRequestMapsTo400() {
        assertProblem(handler.handleBadRequest(new BadRequestException("Bad"), request),
                HttpStatus.BAD_REQUEST, "Bad");
    }

    @Test
    void unauthorizedMapsTo401() {
        assertProblem(handler.handleUnauthorized(new UnauthorizedException("No"), request),
                HttpStatus.UNAUTHORIZED, "No");
    }

    @Test
    void forbiddenMapsTo403() {
        assertProblem(handler.handleForbidden(new ForbiddenException("Nope"), request), HttpStatus.FORBIDDEN, "Nope");
    }

    @Test
    void serviceUnavailableMapsTo503() {
        assertProblem(handler.handleServiceUnavailable(
                new ServiceUnavailableException("Feed unavailable", new IllegalStateException("redis")), request),
                HttpStatus.SERVICE_UNAVAILABLE, "Feed unavailable");
    }

    @Test
    void unexpectedErrorMapsTo500WithoutLeakingTheMessage() {
        ResponseEntity<ProblemDetail> response = handler.handleUnexpected(new IllegalStateException("secret"), request);

        assertProblem(response, HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred");
    }

    @Test
    @SuppressWarnings("unchecked")
    void validationErrorsMapTo400WithFieldList() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "request");
        binding.addError(new FieldError("request", "email", "must be a valid email"));
        MethodParameter parameter = new MethodParameter(
                GlobalExceptionHandlerTest.class.getDeclaredMethod("endpoint", String.class), 0);

        ResponseEntity<Object> response = handler.handleMethodArgumentNotValid(
                new MethodArgumentNotValidException(parameter, binding), new HttpHeaders(), HttpStatus.BAD_REQUEST,
                request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ProblemDetail body = (ProblemDetail) response.getBody();
        assertThat(body.getDetail()).isEqualTo("Validation failed");
        assertThat((List<Map<String, String>>) body.getProperties().get("errors"))
                .containsExactly(Map.of("field", "email", "message", "must be a valid email"));
    }

    @SuppressWarnings("unused")
    private void endpoint(String body) {
    }

    private void assertProblem(ResponseEntity<ProblemDetail> response, HttpStatus status, String detail) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        ProblemDetail body = response.getBody();
        assertThat(body.getStatus()).isEqualTo(status.value());
        assertThat(body.getTitle()).isEqualTo(status.getReasonPhrase());
        assertThat(body.getDetail()).isEqualTo(detail);
        assertThat(body.getInstance()).hasToString("/v1/things/1");
    }
}
