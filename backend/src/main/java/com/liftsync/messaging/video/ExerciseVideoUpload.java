package com.liftsync.messaging.video;

import com.fasterxml.jackson.annotation.JsonIgnore;


public record ExerciseVideoUpload(VideoUploadType type,
                                  Long exerciseVideoId) implements VideoUpload {
    @Override
    public VideoUploadType getType() {
        return type;
    }

    /* Derived from exerciseVideoId, so it is not part of the wire format. */
    @JsonIgnore
    @Override
    public Long getVideoId(){
        return exerciseVideoId;
    }

    public static ExerciseVideoUpload of(Long exerciseVideoId){
        return new ExerciseVideoUpload(VideoUploadType.EXERCISE, exerciseVideoId);
    }


}
