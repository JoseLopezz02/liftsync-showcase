package com.liftsync.config.video;

import org.springframework.boot.context.properties.ConfigurationProperties;


@ConfigurationProperties(prefix = "app.video")
public record VideoProcessingProperties(int threads, int filterThreads) {

    public VideoProcessingProperties {
        requireAtLeastOne(threads, "app.video.threads");
        requireAtLeastOne(filterThreads, "app.video.filter-threads");
    }


    private static void requireAtLeastOne(int value, String property) {
        if (value < 1) {
            throw new IllegalArgumentException(
                    property + " must be at least 1 but was " + value
                            + "; 0 tells ffmpeg to auto-detect and ignore the container CPU limit");
        }
    }
}
