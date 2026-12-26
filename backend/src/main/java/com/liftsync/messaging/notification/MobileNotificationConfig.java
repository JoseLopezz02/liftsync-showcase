package com.liftsync.messaging.notification;

import com.liftsync.config.rabbitmq.properties.MobileNotificationProperties;
import com.liftsync.messaging.common.MessagingTopology;
import org.springframework.amqp.core.Declarables;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class MobileNotificationConfig {

    @Bean
    public Declarables mobileNotificationTopology(MobileNotificationProperties properties) {
        return MessagingTopology.declarables(properties);
    }

}
