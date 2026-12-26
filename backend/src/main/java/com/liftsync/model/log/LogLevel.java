package com.liftsync.model.log;

/**
 * Severity of a persisted log row. Only the two levels worth keeping forever:
 * INFO/DEBUG stay in stdout, WARN and ERROR earn a row.
 */
public enum LogLevel {
    WARN,
    ERROR
}
