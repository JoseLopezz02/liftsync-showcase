package com.liftsync.messaging.email;

import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.liftsync.config.TransactionManager;
import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.config.rabbitmq.properties.EmailMessagingProperties;
import com.liftsync.service.log.SystemLogService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

@ExtendWith(OutputCaptureExtension.class)
class EmailPublisherTest {

    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private final SystemLogService systemLogService = mock(SystemLogService.class);

    private final EmailPublisher emailPublisher = new EmailPublisher(
            rabbitTemplate,
            mock(MessageResolver.class),
            new EmailMessagingProperties("queue", "exchange", "routing", "retry", "retry.exchange", "retry.routing",
                    "dlq", "dlq.exchange", "dlq.routing", "x-retry", "x-reason", 3, 20_000),
            new TransactionManager(systemLogService),
            systemLogService);

    @Test
    @DisplayName("Queuing an email logs its type, never the address: the privacy policy only allows that when it fails")
    void publish_doesNotLogTheRecipient(CapturedOutput output) {
        EmailMessage message = new EmailMessage("athlete@example.com", EmailType.VERIFICATION_CODE, "en", Map.of());

        emailPublisher.publish(message);

        verify(rabbitTemplate).convertAndSend(eq("exchange"), eq("routing"), eq((Object) message), any(MessagePostProcessor.class));
        assertThat(output).contains("Queued email message type=VERIFICATION_CODE");
        assertThat(output).doesNotContain("athlete@example.com");
    }
}
