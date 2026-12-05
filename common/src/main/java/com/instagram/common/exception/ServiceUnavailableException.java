package com.instagram.common.exception;

/** Thrown when a required backing service is down and there is no fallback (HTTP 503). */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
