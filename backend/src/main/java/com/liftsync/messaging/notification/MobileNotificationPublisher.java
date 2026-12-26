package com.liftsync.messaging.notification;

import com.liftsync.config.TransactionManager;
import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.config.rabbitmq.properties.MobileNotificationProperties;
import com.liftsync.exception.ServiceUnavailableException;
import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
public class MobileNotificationPublisher {

    private static final Logger logger = LoggerFactory.getLogger(MobileNotificationPublisher.class);

    private final RabbitTemplate rabbitTemplate;
    private final MessageResolver messageResolver;
    private final MobileNotificationProperties mobileNotificationProperties;
    private final TransactionManager transactionManager;
    private final SystemLogService systemLogService;

    public MobileNotificationPublisher(RabbitTemplate rabbitTemplate,
                                       MessageResolver messageResolver,
                                       MobileNotificationProperties mobileNotificationProperties,
                                       TransactionManager transactionManager,
                                       SystemLogService systemLogService) {
        this.rabbitTemplate = rabbitTemplate;
        this.messageResolver = messageResolver;
        this.mobileNotificationProperties = mobileNotificationProperties;
        this.transactionManager = transactionManager;
        this.systemLogService = systemLogService;
    }

    public void publish(MobileNotification mobileNotification) {
        transactionManager.runAfterCommit(() ->
                publish(
                    mobileNotification,
                    mobileNotificationProperties.exchange(),
                    mobileNotificationProperties.routingKey(),
                        null,
                        null
                ));

        logger.info("Notification published to user={} type={}",
                mobileNotification.userId(),
                mobileNotification.type());
    }

    private void publish(MobileNotification mobileNotification,
                         String exchange,
                         String routingKey,
                         Integer retryCount,
                         String failureReason) {
        try {

            rabbitTemplate.convertAndSend(
                    exchange,
                    routingKey,
                    mobileNotification,
                    message->{

                        if(retryCount != null){
                            message.getMessageProperties()
                                    .setHeader(mobileNotificationProperties.retryCountHeader(), retryCount);
                        }

                        if(failureReason != null && !failureReason.isBlank()) {
                            message.getMessageProperties()
                                    .setHeader(mobileNotificationProperties.failureReasonHeader(), failureReason);
                        }


                        return message;
                    }
            );


        } catch (AmqpException ex) {
            String message = messageResolver.getMessage("error.push.notification.queue");
            throw new ServiceUnavailableException(message, ex);
        }
    }

    public void publishToDeadLetter(MobileNotification notification, String error) {
        publish(
                notification,
                mobileNotificationProperties.dlqExchange(),
                mobileNotificationProperties.dlqRoutingKey(),
                null,
                error
        );

        systemLogService.error(
                LogReason.QUEUE_MOBILE_NOTIFICATION,
                MobileNotificationPublisher.class,
                "Dead-lettered push notification userId={} type={} reason={}",
                notification.userId(),
                notification.type(),
                error
        );
    }

    public void publishToRetry(MobileNotification notification, int nextRetryCount, String error) {
        publish(
                notification,
                mobileNotificationProperties.retryExchange(),
                mobileNotificationProperties.retryRoutingKey(),
                nextRetryCount,
                error
        );

        systemLogService.warn(
                LogReason.QUEUE_MOBILE_NOTIFICATION,
                MobileNotificationPublisher.class,
                "Retrying push notification userId={} type={} attempt={}/{} reason={}",
                notification.userId(),
                notification.type(),
                nextRetryCount,
                mobileNotificationProperties.maxRetries(),
                error
        );
    }
}
