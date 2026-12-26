package com.liftsync.validation.annotation;

import com.liftsync.config.interceptor.ratelimit.RateLimiterStrategy;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimit {
    int limit() default 10;
    long windowSeconds() default 60;
    RateLimiterStrategy strategy() default RateLimiterStrategy.IP_OR_USER_ID;
}
