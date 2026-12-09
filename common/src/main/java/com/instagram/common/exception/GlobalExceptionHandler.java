package com.instagram.common.exception;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Maps the shared exceptions, validation errors and unexpected errors to RFC 7807
 * {@code application/problem+json}. Framework exceptions (bad JSON, 404, 405...) are handled by the parent class.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * Maps {@link NotFoundException} to 404.
     *
     * @param ex the exception
     * @param request the current request
     * @return a problem+json response
     */
    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(NotFoundException ex, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, ex.getMessage(), request);
    }

    /**
     * Maps {@link ConflictException} to 409.
     *
     * @param ex the exception
     * @param request the current request
     * @return a problem+json response
     */
    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<ProblemDetail> handleConflict(ConflictException ex, WebRequest request) {
        return problem(HttpStatus.CONFLICT, ex.getMessage(), request);
    }

    /**
     * Maps {@link BadRequestException} to 400.
     *
     * @param ex the exception
     * @param request the current request
     * @return a problem+json response
     */
    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ProblemDetail> handleBadRequest(BadRequestException ex, WebRequest request) {
        return problem(HttpStatus.BAD_REQUEST, ex.getMessage(), request);
    }

    /**
     * Maps {@link UnauthorizedException} to 401.
     *
     * @param ex the exception
     * @param request the current request
     * @return a problem+json response
     */
    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ProblemDetail> handleUnauthorized(UnauthorizedException ex, WebRequest request) {
        return problem(HttpStatus.UNAUTHORIZED, ex.getMessage(), request);
    }

    /**
     * Maps {@link ForbiddenException} to 403.
     *
     * @param ex the exception
     * @param request the current request
     * @return a problem+json response
     */
    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ProblemDetail> handleForbidden(ForbiddenException ex, WebRequest request) {
        return problem(HttpStatus.FORBIDDEN, ex.getMessage(), request);
    }

    /**
     * Maps {@link ServiceUnavailableException} to 503; the cause is logged.
     *
     * @param ex the exception
     * @param request the current request
     * @return a problem+json response
     */
    @ExceptionHandler(ServiceUnavailableException.class)
    public ResponseEntity<ProblemDetail> handleServiceUnavailable(ServiceUnavailableException ex, WebRequest request) {
        LOG.warn("Service unavailable: {}", ex.getMessage(), ex.getCause());
        return problem(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage(), request);
    }

    /**
     * Maps any unexpected error to 500 without leaking its message; the cause is logged.
     *
     * @param ex the exception
     * @param request the current request
     * @return a problem+json response
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, WebRequest request) {
        LOG.error("Unexpected error", ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred", request);
    }

    /**
     * Maps bean validation failures to 400 with an {@code errors} list of field and message.
     *
     * @param ex the validation exception
     * @param headers response headers
     * @param status the status chosen by the parent (400)
     * @param request the current request
     * @return a problem+json response
     */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> Map.of("field", e.getField(), "message", String.valueOf(e.getDefaultMessage())))
                .toList();
        ProblemDetail body = problemDetail(HttpStatus.BAD_REQUEST, "Validation failed", request);
        body.setProperty("errors", errors);
        return ResponseEntity.badRequest().headers(headers).body(body);
    }

    private ResponseEntity<ProblemDetail> problem(HttpStatus status, String detail, WebRequest request) {
        return ResponseEntity.status(status).body(problemDetail(status, detail, request));
    }

    private ProblemDetail problemDetail(HttpStatus status, String detail, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(status.getReasonPhrase());
        if (request instanceof ServletWebRequest servletRequest) {
            problem.setInstance(URI.create(servletRequest.getRequest().getRequestURI()));
        }
        return problem;
    }
}
