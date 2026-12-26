package com.liftsync.messaging.video;

import com.fasterxml.jackson.annotation.JsonIgnore;

/*
 * Record that represents the upload of video that need to be processed for video quality security
 *  and for video conversion, to prevent browser stream conflicts
 */
public record ChatContentUpload(VideoUploadType type,
                                Long chatContentId) implements VideoUpload {
    @Override
    public VideoUploadType getType() {
        return type;
    }

    /* Derived from chatContentId, so it is not part of the wire format. */
    @JsonIgnore
    @Override
    public Long getVideoId(){
        return chatContentId;
    }

    public static ChatContentUpload of(Long videoId){
        return new ChatContentUpload(VideoUploadType.CHAT_CONTENT, videoId);
    }
}
