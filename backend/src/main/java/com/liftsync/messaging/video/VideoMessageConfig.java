package com.liftsync.messaging.video;

import com.liftsync.config.rabbitmq.properties.VideoUploadProperties;
import com.liftsync.messaging.common.MessagingTopology;
import org.springframework.amqp.core.Declarables;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class VideoMessageConfig {

    @Bean
    public Declarables videoTopology(VideoUploadProperties properties) {
        return MessagingTopology.declarables(properties);
    }
}
