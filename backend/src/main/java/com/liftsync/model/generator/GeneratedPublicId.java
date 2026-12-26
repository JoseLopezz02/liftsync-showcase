package com.liftsync.model.generator;

import org.hibernate.annotations.ValueGenerationType;

import java.lang.annotation.*;

@Documented
@ValueGenerationType(generatedBy = PublicIdGenerator.class)
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface GeneratedPublicId {}
