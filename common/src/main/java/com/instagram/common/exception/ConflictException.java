package com.instagram.common.exception;

/** Thrown when the request conflicts with the current state (HTTP 409). */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
