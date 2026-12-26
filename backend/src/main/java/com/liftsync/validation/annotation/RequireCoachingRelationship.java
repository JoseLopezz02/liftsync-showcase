package com.liftsync.validation.annotation;

import java.lang.annotation.*;

@Documented
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireCoachingRelationship {
    /**
     * Name of the @PathVariable that carries the athlete public id.
     */
    String athleteIdParam() default "athleteId";
}
