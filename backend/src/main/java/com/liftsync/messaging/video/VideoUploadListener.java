package com.liftsync.messaging.video;

import com.liftsync.config.rabbitmq.properties.VideoUploadProperties;
import com.liftsync.exception.VideoUploadException;
import com.liftsync.messaging.video.handler.VideoJobHandler;
import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class VideoUploadListener {

    private final SystemLogService systemLogService;
    private final VideoUploadPublisher videoUploadPublisher;
    private final VideoUploadProperties videoUploadProperties;
    private final VideoJobHandlerRegistry registry;

    public VideoUploadListener(SystemLogService systemLogService,
                               VideoUploadPublisher videoUploadPublisher,
                               VideoUploadProperties videoUploadProperties,
                               VideoJobHandlerRegistry registry) {
        this.systemLogService = systemLogService;
        this.videoUploadPublisher = videoUploadPublisher;
        this.videoUploadProperties = videoUploadProperties;
        this.registry = registry;
    }

    /*
     * concurrency is capped because encoding is CPU bound and shares this JVM with
     * the web threads - the default pool would let a burst of uploads starve them.
    */
    @RabbitListener(queues = "${app.messaging.video.queue}", concurrency = "${app.messaging.video.max-concurrency}")
    public void receiveVideoUpload(VideoUpload videoJob, Message message) {

        VideoJobHandler handler;
        try {

            handler = registry.handleFor(videoJob);
            handler.validate(videoJob);

        } catch (VideoUploadException ex) {

            systemLogService.error(
                    LogReason.QUEUE_VIDEO_UPLOAD,
                    VideoUploadListener.class,
                    "Rejecting invalid video upload message type={} VideoId={} reason={}",
                    videoJob != null ? videoJob.getType() : null,
                    videoJob != null ? videoJob.getVideoId() : null,
                    ex.getMessage(),
                    ex
            );

            if (videoJob != null) {
                videoUploadPublisher.publishToDeadLetter(videoJob, ex.getMessage());
            }


            throw new AmqpRejectAndDontRequeueException(ex.getMessage(), ex);
        }

        ProcessingAttemptClaim attemptClaim;
        try {
            attemptClaim = handler.claimAttempts(videoJob.getVideoId(), maxProcessingAttempts());
        } catch (Exception ex) {
            handleAttemptClaimFailure(videoJob, message, ex);
            throw new AmqpRejectAndDontRequeueException(ex.getMessage(), ex);
        }

        if (attemptClaim.status() == ProcessAttemptStatus.OBSOLETE) {
            systemLogService.warn(
                    LogReason.QUEUE_VIDEO_UPLOAD,
                    VideoUploadListener.class,
                    "Skipping obsolete video upload VideoId={} - row missing or no longer PROCESSING",
                    videoJob.getVideoId()
            );
            return;
        }

        if (attemptClaim.status() == ProcessAttemptStatus.EXHAUSTED) {
            String failureReason = "Video processing retry limit exhausted before a new attempt could start.";

            systemLogService.warn(
                    LogReason.QUEUE_VIDEO_UPLOAD,
                    VideoUploadListener.class,
                    "Video processing exhausted VideoId={} attempts={}/{}",
                    videoJob.getVideoId(),
                    attemptClaim.attemptNumber(),
                    maxProcessingAttempts()
            );

            notifyFailed(videoJob, handler, failureReason);

            return;
        }

        try {

            handler.process(videoJob);

        } catch (Exception ex) {
            handleProcessingFailure(videoJob, handler, attemptClaim.attemptNumber(), ex);
            throw new AmqpRejectAndDontRequeueException(ex.getMessage(), ex);
        }
    }

    /**
     * Notify the failure to the letter queue, the entity and the websocket.
     *
     * <p>Dead-lettering is protocol and stays here; marking the row and announcing
     * it are the handler's, so this reads the same whichever kind of video failed.
     */
    private void notifyFailed(VideoUpload videoUpload, VideoJobHandler handler, String failureReason){

        videoUploadPublisher.publishToDeadLetter(videoUpload, failureReason);
        handler.markFailed(videoUpload.getVideoId(), failureReason);
        handler.broadcastFailed(videoUpload.getVideoId());

    }

    private void handleProcessingFailure(VideoUpload videoUpload,
                                         VideoJobHandler handler,
                                         int attemptNumber,
                                         Exception ex) {
        String failureReason = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();

        systemLogService.warn(
                LogReason.QUEUE_VIDEO_UPLOAD,
                VideoUploadListener.class,
                "Video processing failed VideoId={} attempt={}/{} reason={}",
                videoUpload.getVideoId(),
                attemptNumber,
                maxProcessingAttempts(),
                failureReason,
                ex
        );

        if (attemptNumber < maxProcessingAttempts()) {
            videoUploadPublisher.publishToRetry(videoUpload, attemptNumber, failureReason);
            return;
        }

        notifyFailed(videoUpload, handler, failureReason);
    }

    /**
     * No encode has started if acquiring the durable claim fails, so retain the
     * original header-based delayed retry behaviour for this infrastructure path.
     */
    private void handleAttemptClaimFailure(VideoUpload videoUpload, Message message, Exception ex) {
        String failureReason = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        int nextRetryCount = getRetryCount(message) + 1;

        systemLogService.warn(
                LogReason.QUEUE_VIDEO_UPLOAD,
                VideoUploadListener.class,
                "Could not claim video processing attempt VideoId={} retry={}/{} reason={}",
                videoUpload.getVideoId(),
                nextRetryCount,
                videoUploadProperties.maxRetries(),
                failureReason,
                ex
        );

        if (nextRetryCount <= videoUploadProperties.maxRetries()) {
            videoUploadPublisher.publishToRetry(videoUpload, nextRetryCount, failureReason);
            return;
        }

        videoUploadPublisher.publishToDeadLetter(videoUpload, failureReason);
    }

    private int getRetryCount(Message message) {
        if (message == null) {
            return 0;
        }

        Object retryCount = message.getMessageProperties()
                .getHeaders()
                .get(videoUploadProperties.retryCountHeader());

        return retryCount instanceof Number number ? number.intValue() : 0;
    }

    private int maxProcessingAttempts() {
        return Math.addExact(videoUploadProperties.maxRetries(), 1);
    }
}
