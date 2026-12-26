package com.liftsync.messaging.notification;

import com.liftsync.config.rabbitmq.properties.MobileNotificationProperties;
import com.liftsync.exception.MobileNotificationValidationException;
import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;
import com.liftsync.service.mobile.MobileService;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.amqp.core.Message;

@Component
public class MobileNotificationListener {

    private final MobileService mobileService;
    private final MobileNotificationDispatcher mobileNotificationDispatcher;
    private final MobileNotificationPublisher mobileNotificationPublisher;
    private final MobileNotificationProperties mobileNotificationProperties;
    private final SystemLogService systemLogService;

    public MobileNotificationListener(MobileService mobileService,
                                      MobileNotificationDispatcher mobileNotificationDispatcher,
                                      MobileNotificationPublisher mobileNotificationPublisher,
                                      MobileNotificationProperties mobileNotificationProperties,
                                      SystemLogService systemLogService) {
        this.mobileService = mobileService;
        this.mobileNotificationDispatcher = mobileNotificationDispatcher;
        this.mobileNotificationPublisher = mobileNotificationPublisher;
        this.mobileNotificationProperties = mobileNotificationProperties;
        this.systemLogService = systemLogService;
    }


    @RabbitListener(queues = "${app.messaging.mobile-notification.queue}")
    public void receiveMobileNotification(MobileNotification notification, Message message) {
        try {

            mobileService.validateNotificationToPublish(notification);
            mobileNotificationDispatcher.dispatch(notification);

        }catch(MobileNotificationValidationException ex){

            systemLogService.error(
                    LogReason.QUEUE_MOBILE_NOTIFICATION,
                    MobileNotificationListener.class,
                    "Rejecting invalid mobile push notification type={} to={} reason={}",
                    notification != null ? notification.type() : null,
                    notification != null ? notification.userId() : null,
                    ex.getMessage(),
                    ex
            );

            if (notification != null) {
                mobileNotificationPublisher.publishToDeadLetter(notification, ex.getMessage());
            }

            throw new AmqpRejectAndDontRequeueException(ex.getMessage(), ex);


        } catch (Exception ex) {

            handleProcessingFailure(notification, message, ex);
            throw new AmqpRejectAndDontRequeueException(ex.getMessage(), ex);

        }

    }

    private void handleProcessingFailure(MobileNotification notification, Message message, Exception ex) {
        String error = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        int currRetryCount = getRetryCount(message);
        int nextRetryCount = currRetryCount + 1;

        systemLogService.warn(
                LogReason.QUEUE_MOBILE_NOTIFICATION,
                MobileNotificationListener.class,
                "Notification processing failed type={} to={} retry={}/{} reason={}",
                notification != null ? notification.type() : null,
                notification != null ? notification.userId() : null,
                nextRetryCount,
                mobileNotificationProperties.maxRetries(),
                error,
                ex
        );

        if (notification == null) {
            return;
        }

        if (nextRetryCount <= mobileNotificationProperties.maxRetries()) {
            mobileNotificationPublisher.publishToRetry(notification, nextRetryCount, error);
            return;
        }

        mobileNotificationPublisher.publishToDeadLetter(notification, error);
    }

    private int getRetryCount(Message message) {
        if (message == null) return 0;

        Object retryCount = message.getMessageProperties()
                .getHeaders()
                .get(mobileNotificationProperties.retryCountHeader());

        if(retryCount instanceof Number number) return number.intValue();

        return 0;
    }
}
