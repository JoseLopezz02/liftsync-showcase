package com.liftsync.exception;

import org.springframework.http.HttpStatus;

public class UpgradeRequiredException extends ApiException{
    public UpgradeRequiredException(String message) {
        super(HttpStatus.UPGRADE_REQUIRED, message);
    }
}
