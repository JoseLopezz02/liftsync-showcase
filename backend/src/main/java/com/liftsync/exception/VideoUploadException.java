package com.liftsync.exception;

/*
 * Exception returns a 500. Handled by the GlobalExceptionHandler on the generic exception case.
 */
public class VideoUploadException extends RuntimeException {
    public VideoUploadException(String message) {
        super(message);
    }
}
