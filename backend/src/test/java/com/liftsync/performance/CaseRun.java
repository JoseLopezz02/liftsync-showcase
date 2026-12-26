package com.liftsync.performance;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.liftsync.model.user.User;

final class CaseRun {

    private final PerformanceCase performanceCase;
    private final PerformanceWorld world;
    private final int index;

    CaseRun(PerformanceCase performanceCase, PerformanceWorld world, int index) {
        this.performanceCase = performanceCase;
        this.world = world;
        this.index = index;
    }

    PerformanceWorld world() {
        return world;
    }

    /** 0 is the warm-up call, 1..N the timed ones. */
    int index() {
        return index;
    }

    MockHttpServletRequestBuilder anonymous(Object... uriVars) {
        return MockMvcRequestBuilders.request(performanceCase.method(), performanceCase.path(), uriVars);
    }

    MockHttpServletRequestBuilder as(User caller, Object... uriVars) {
        return anonymous(uriVars).header(HttpHeaders.AUTHORIZATION, bearer(caller));
    }

    MockHttpServletRequestBuilder json(User caller, Object body, Object... uriVars) {
        return as(caller, uriVars).contentType(MediaType.APPLICATION_JSON).content(world.json(body));
    }

    MockHttpServletRequestBuilder anonymousJson(Object body, Object... uriVars) {
        return anonymous(uriVars).contentType(MediaType.APPLICATION_JSON).content(world.json(body));
    }

    MockMultipartHttpServletRequestBuilder anonymousMultipart(Object... uriVars) {
        return MockMvcRequestBuilders.multipart(performanceCase.method(), performanceCase.path(), uriVars);
    }

    MockMultipartHttpServletRequestBuilder multipart(User caller, Object... uriVars) {
        MockMultipartHttpServletRequestBuilder builder = anonymousMultipart(uriVars);
        builder.header(HttpHeaders.AUTHORIZATION, bearer(caller));
        return builder;
    }

    private String bearer(User caller) {
        return "Bearer " + world.token(caller);
    }
}
