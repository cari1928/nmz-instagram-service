package com.instagram.common.exception;

/** Thrown when the caller is not authenticated (HTTP 401). */
public class UnauthorizedException extends RuntimeException {

    public UnauthorizedException(String message) {
        super(message);
    }
}
