package com.liftsync.config.rabbitmq;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/*
 * Broker-wide concerns only. Every queue/exchange/binding is declared by the
 * topology bean of its own messaging package (see MessagingTopology).
 */
@Configuration
public class RabbitMQConfig {

    /**
     * Packages whose payloads the listeners are allowed to deserialize.
     *
     * <p>Spring AMQP 4 stopped trusting every package by default (it now ships with only
     * {@code java.util} and {@code java.lang}), so the message payloads have to be declared or every
     * consumer fails with {@code IllegalArgumentException} and the message ends up in the DLQ. These are the consumers
     * or packages under the project that consume RabbitMQ
     */
    private static final String[] TRUSTED_PAYLOAD_PACKAGES = {
            "com.liftsync.messaging.email",
            "com.liftsync.messaging.video"
    };

    @Bean
    public JacksonJsonMessageConverter jacksonJsonMessageConverter() {


        JsonMapper jsonMapper = JsonMapper.builder()
                //Take in mind futures emails with dates
                .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();

        JacksonJsonMessageConverter converter = new JacksonJsonMessageConverter(jsonMapper);
        converter.getJavaTypeMapper().addTrustedPackages(TRUSTED_PAYLOAD_PACKAGES);

        return converter;
    }
}
