package com.liftsync.exception;

/*
 * Exception returns a 500. Handled by the GlobalExceptionHandler on the generic exception case.
 */
public class MobileNotificationValidationException extends RuntimeException {
    public MobileNotificationValidationException(String message) {
        super(message);
    }
}
