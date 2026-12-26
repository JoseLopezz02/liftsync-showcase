package com.liftsync.model.log;

import com.liftsync.model.audit.CreationAudited;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;


@Entity
public class SystemLog extends CreationAudited {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "log_level", nullable = false, length = 16)
    private LogLevel logLevel;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason", nullable = false, length = 64)
    private LogReason reason;

    /** Simple name of the class that raised it, e.g. {@code EmailListener}. */
    @Column(name = "source", nullable = false, length = 150)
    private String source;

    @Column(name = "message", nullable = false, length = 1000)
    private String message;

    /** Fully qualified throwable class. Null when nothing was thrown. */
    @Column(name = "exception_type", length = 255)
    private String exceptionType;

    /** Truncated stack trace. Null when nothing was thrown. */
    @Column(name = "stack_trace", columnDefinition = "TEXT")
    private String stackTrace;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public LogLevel getLogLevel() {
        return logLevel;
    }

    public void setLogLevel(LogLevel logLevel) {
        this.logLevel = logLevel;
    }

    public LogReason getReason() {
        return reason;
    }

    public void setReason(LogReason reason) {
        this.reason = reason;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getExceptionType() {
        return exceptionType;
    }

    public void setExceptionType(String exceptionType) {
        this.exceptionType = exceptionType;
    }

    public String getStackTrace() {
        return stackTrace;
    }

    public void setStackTrace(String stackTrace) {
        this.stackTrace = stackTrace;
    }
}
