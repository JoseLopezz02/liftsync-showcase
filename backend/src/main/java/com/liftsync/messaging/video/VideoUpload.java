package com.liftsync.messaging.video;

public sealed interface VideoUpload permits ExerciseVideoUpload, ChatContentUpload {

    VideoUploadType getType();
    Long getVideoId();
}
