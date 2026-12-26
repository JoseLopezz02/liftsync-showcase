package com.liftsync.messaging.video;

import com.liftsync.config.TransactionManager;
import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.config.rabbitmq.properties.VideoUploadProperties;
import com.liftsync.exception.ServiceUnavailableException;
import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;

import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

@Component
public class VideoUploadPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final MessageResolver messageResolver;
    private final VideoUploadProperties videoUploadProperties;
    private final TransactionManager transactionManager;
    private final SystemLogService systemLogService;

    public VideoUploadPublisher(RabbitTemplate rabbitTemplate,
                                MessageResolver messageResolver,
                                VideoUploadProperties videoUploadProperties,
                                TransactionManager transactionManager,
                                SystemLogService systemLogService) {
        this.rabbitTemplate = rabbitTemplate;
        this.messageResolver = messageResolver;
        this.videoUploadProperties = videoUploadProperties;
        this.transactionManager = transactionManager;
        this.systemLogService = systemLogService;
    }

    /**
     * Queue an encode job.
     *
     * <p>Published after commit: the consumer resolves the job by row id, so
     * publishing inside the transaction lets the worker look up a row that is not
     * visible yet - or one that a rollback means will never exist at all.
     */
    public void publish(VideoUpload videoUpload) {
        transactionManager.runAfterCommit(() ->
                publish(
                        videoUpload,
                        videoUploadProperties.exchange(),
                        videoUploadProperties.routingKey(),
                        null,
                        null
                )
        );
    }

    public void publishToRetry(VideoUpload videoUpload, int retryCount, String failureReason) {
        publish(
                videoUpload,
                videoUploadProperties.retryExchange(),
                videoUploadProperties.retryRoutingKey(),
                retryCount,
                failureReason
        );

        systemLogService.warn(
                LogReason.QUEUE_VIDEO_UPLOAD,
                VideoUploadPublisher.class,
                "Retrying video upload type={} exerciseVideoId={} attempt={}/{}",
                videoUpload.getType(),
                videoUpload.getVideoId(),
                retryCount,
                videoUploadProperties.maxRetries()
        );
    }

    public void publishToDeadLetter(VideoUpload videoUpload, String failureReason) {
        publish(
                videoUpload,
                videoUploadProperties.dlqExchange(),
                videoUploadProperties.dlqRoutingKey(),
                null,
                failureReason
        );

        systemLogService.error(
                LogReason.QUEUE_VIDEO_UPLOAD,
                VideoUploadPublisher.class,
                "Dead-lettered video upload type={} exerciseVideoId={} reason={}",
                videoUpload.getType(),
                videoUpload.getVideoId(),
                failureReason
        );
    }

    private void publish(VideoUpload videoUpload,
                         String exchange,
                         String routingKey,
                         Integer retryCount,
                         String failureReason) {
        try {

            rabbitTemplate.convertAndSend(
                    exchange,
                    routingKey,
                    videoUpload,
                    message -> {

                        if (retryCount != null) {
                            message.getMessageProperties()
                                    .setHeader(videoUploadProperties.retryCountHeader(), retryCount);
                        }

                        if (failureReason != null && !failureReason.isBlank()) {
                            message.getMessageProperties()
                                    .setHeader(videoUploadProperties.failureReasonHeader(), failureReason);
                        }

                        return message;
                    }
            );

        } catch (AmqpException ex) {
            String message = messageResolver.getMessage("error.video.queue");
            throw new ServiceUnavailableException(message, ex);
        }
    }
}
