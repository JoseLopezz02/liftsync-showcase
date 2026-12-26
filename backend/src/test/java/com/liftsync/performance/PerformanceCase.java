package com.liftsync.performance;

import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.RequestBuilder;

import static com.liftsync.performance.PerformanceCategory.READ;
import static com.liftsync.performance.PerformanceCategory.WRITE;

/**
 * One endpoint under measurement. {@code path} is the mapping exactly as Spring registers it, so
 * the coverage check can match it against the handler mappings; the factory expands it per run.
 */
record PerformanceCase(HttpMethod method,
                       String path,
                       PerformanceCategory category,
                       int expectedStatus,
                       Long ceilingOverrideMs,
                       String overrideReason,
                       String knownBroken,
                       RequestFactory factory) {

    @FunctionalInterface
    interface RequestFactory {
        // Runs outside the timer: anything a write needs (a fresh row, the current version) is prepared here.
        RequestBuilder build(CaseRun run) throws Exception;
    }

    static PerformanceCase get(String path, RequestFactory factory) {
        return new PerformanceCase(HttpMethod.GET, path, READ, 200, null, null, null, factory);
    }

    static PerformanceCase post(String path, RequestFactory factory) {
        return new PerformanceCase(HttpMethod.POST, path, WRITE, 200, null, null, null, factory);
    }

    static PerformanceCase put(String path, RequestFactory factory) {
        return new PerformanceCase(HttpMethod.PUT, path, WRITE, 200, null, null, null, factory);
    }

    static PerformanceCase patch(String path, RequestFactory factory) {
        return new PerformanceCase(HttpMethod.PATCH, path, WRITE, 200, null, null, null, factory);
    }

    static PerformanceCase delete(String path, RequestFactory factory) {
        return new PerformanceCase(HttpMethod.DELETE, path, WRITE, 200, null, null, null, factory);
    }

    PerformanceCase category(PerformanceCategory value) {
        return new PerformanceCase(method, path, value, expectedStatus, ceilingOverrideMs, overrideReason, knownBroken, factory);
    }

    PerformanceCase status(int value) {
        return new PerformanceCase(method, path, category, value, ceilingOverrideMs, overrideReason, knownBroken, factory);
    }

    PerformanceCase ceiling(long ms, String reason) {
        return new PerformanceCase(method, path, category, expectedStatus, ms, reason, knownBroken, factory);
    }

    /**
     * A bug that keeps the endpoint from answering at all. The case still runs: while it fails it is
     * reported BROKEN without failing the build, and the day it passes it is timed like any other.
     */
    PerformanceCase broken(String reason) {
        return new PerformanceCase(method, path, category, expectedStatus, ceilingOverrideMs, overrideReason, reason, factory);
    }

    String key() {
        return method.name() + " " + path;
    }

    boolean writes() {
        return method != HttpMethod.GET;
    }
}
