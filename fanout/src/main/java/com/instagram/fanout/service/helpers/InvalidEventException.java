package com.instagram.fanout.service.helpers;

/** The Kafka message is not a valid {@code PostPublished} event. Never retried: the same bytes fail again. */
public class InvalidEventException extends RuntimeException {

    public InvalidEventException(String message, Throwable cause) {
        super(message, cause);
    }

    public InvalidEventException(String message) {
        super(message);
    }
}
