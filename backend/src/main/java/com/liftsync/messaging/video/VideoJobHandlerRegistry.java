package com.liftsync.messaging.video;

import com.liftsync.exception.VideoUploadException;
import com.liftsync.messaging.video.handler.VideoJobHandler;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class VideoJobHandlerRegistry {

    private final Map<VideoUploadType, VideoJobHandler> handlers;

    public VideoJobHandlerRegistry(List<VideoJobHandler> handlers) {
        this.handlers = handlers.stream()
                .collect(Collectors.toUnmodifiableMap(VideoJobHandler::getType, Function.identity()));

    }


    public VideoJobHandler handleFor(VideoUpload job){
        if (job == null) {
            throw new VideoUploadException("No video upload payload to resolve a handler for");
        }

        VideoJobHandler videoJobHandler = handlers.get(job.getType());

        if(videoJobHandler == null){
            throw new VideoUploadException("No handler found for video upload type: " + job.getType());
        }

        return videoJobHandler;
    }
}
