package com.liftsync.messaging.email;

import com.liftsync.config.TransactionManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import com.liftsync.config.rabbitmq.properties.EmailMessagingProperties;
import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.exception.ServiceUnavailableException;
import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;

@Component
public class EmailPublisher {

    private static final Logger logger = LoggerFactory.getLogger(EmailPublisher.class);

    private final RabbitTemplate rabbitTemplate;
    private final MessageResolver messageResolver;
    private final EmailMessagingProperties emailMessagingProperties;
    private final TransactionManager transactionManager;
    private final SystemLogService systemLogService;


    public EmailPublisher(
            RabbitTemplate rabbitTemplate,
            MessageResolver messageResolver,
            EmailMessagingProperties emailMessagingProperties,
            TransactionManager transactionManager,
            SystemLogService systemLogService
    ) {
        this.rabbitTemplate = rabbitTemplate;
        this.messageResolver = messageResolver;
        this.emailMessagingProperties = emailMessagingProperties;
        this.transactionManager = transactionManager;
        this.systemLogService = systemLogService;
    }

    public void publish(EmailMessage emailMessage) {
        transactionManager.runAfterCommit(() ->
                publish(
                    emailMessage,
                    emailMessagingProperties.exchange(),
                    emailMessagingProperties.routingKey(),
                    null,
                    null
                )
        );

        // No recipient here: the privacy policy says the logs hold an address only when an email fails.
        logger.info("Queued email message type={}", emailMessage.type());
    }

    public void publishToRetry(EmailMessage emailMessage, int retryCount, String failureReason) {
        publish(
                emailMessage,
                emailMessagingProperties.retryExchange(),
                emailMessagingProperties.retryRoutingKey(),
                retryCount,
                failureReason
        );

        systemLogService.warn(
                LogReason.QUEUE_EMAIL,
                EmailPublisher.class,
                "Retrying email message type={} to={} attempt={}/{} reason={}",
                emailMessage.type(),
                emailMessage.to(),
                retryCount,
                emailMessagingProperties.maxRetries(),
                failureReason
        );
    }

    public void publishToDeadLetter(EmailMessage emailMessage, String failureReason) {
        publish(
                emailMessage,
                emailMessagingProperties.dlqExchange(),
                emailMessagingProperties.dlqRoutingKey(),
                null,
                failureReason
        );

        systemLogService.error(
                LogReason.QUEUE_EMAIL,
                EmailPublisher.class,
                "Dead-lettered email message type={} to={} reason={}",
                emailMessage.type(),
                emailMessage.to(),
                failureReason
        );
    }

    private void publish(
            EmailMessage emailMessage,
            String exchange,
            String routingKey,
            Integer retryCount,
            String failureReason
    ) {
        try {

            rabbitTemplate.convertAndSend(
                    exchange,
                    routingKey,
                    emailMessage,
                    message -> {

                        if (retryCount != null) {
                            message.getMessageProperties()
                                    .setHeader(emailMessagingProperties.retryCountHeader(), retryCount);
                        }

                        if (failureReason != null && !failureReason.isBlank()) {
                            message.getMessageProperties()
                                    .setHeader(emailMessagingProperties.failureReasonHeader(), failureReason);
                        }

                        return message;
                    }
            );

        } catch (AmqpException ex) {

            // The broker is unreachable, so the retry/DLQ path is unavailable too -
            // this row is the only record that the email was lost.
            systemLogService.error(
                    LogReason.QUEUE_EMAIL,
                    EmailPublisher.class,
                    "Email queue unreachable exchange={} routingKey={} type={} to={}",
                    exchange,
                    routingKey,
                    emailMessage.type(),
                    emailMessage.to(),
                    ex
            );

            String message = messageResolver.getMessage("error.email.queue");
            throw new ServiceUnavailableException(message, ex);
        }
    }
}
