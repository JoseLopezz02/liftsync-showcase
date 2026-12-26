package com.liftsync.config.amazon;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

@Configuration
public class S3SignedUrlProperties {

    private final long avatarMinutes;
    private final long coachTitleMinutes;
    private final long coachingLogoMinutes;
    private final long questionnairePhotoMinutes;
    private final long chatMediaMinutes;
    private final long blockVideoMinutes;

    public S3SignedUrlProperties(
            @Value("${aws.s3.signed-url.avatar.expiration-minutes}") long avatarMinutes,
            @Value("${aws.s3.signed-url.coach-title.expiration-minutes}") long coachTitleMinutes,
            @Value("${aws.s3.signed-url.coaching-logo.expiration-minutes}") long coachingLogoMinutes,
            @Value("${aws.s3.signed-url.questionnaire-photo.expiration-minutes}") long questionnairePhotoMinutes,
            @Value("${aws.s3.signed-url.chat-media.expiration-minutes}") long chatMediaMinutes,
            @Value("${aws.s3.signed-url.block-video.expiration-minutes}") long blockVideoMinutes
    ) {
        this.blockVideoMinutes = blockVideoMinutes;
        this.avatarMinutes = avatarMinutes;
        this.coachTitleMinutes = coachTitleMinutes;
        this.coachingLogoMinutes = coachingLogoMinutes;
        this.questionnairePhotoMinutes = questionnairePhotoMinutes;
        this.chatMediaMinutes = chatMediaMinutes;
    }


    public Duration avatarDuration() {
        return Duration.ofMinutes(avatarMinutes);
    }

    public Duration coachTitleDuration() {
        return Duration.ofMinutes(coachTitleMinutes);
    }

    public Duration coachingLogoDuration() {
        return Duration.ofMinutes(coachingLogoMinutes);
    }

    public Duration questionnairePhotoDuration() {
        return Duration.ofMinutes(questionnairePhotoMinutes);
    }

    public Duration chatMediaDuration() {
        return Duration.ofMinutes(chatMediaMinutes);
    }

    public Duration blockVideoDuration() {
        return Duration.ofMinutes(blockVideoMinutes);
    }
}
