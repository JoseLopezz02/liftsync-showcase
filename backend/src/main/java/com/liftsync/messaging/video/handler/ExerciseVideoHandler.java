package com.liftsync.messaging.video.handler;

import com.liftsync.exception.VideoUploadException;
import com.liftsync.messaging.video.ExerciseVideoUpload;
import com.liftsync.messaging.video.ProcessingAttemptClaim;
import com.liftsync.messaging.video.VideoUpload;
import com.liftsync.messaging.video.VideoUploadType;
import com.liftsync.service.block.BlockVideoNotifier;
import com.liftsync.service.block.ExerciseVideoService;
import com.liftsync.service.media.VideoTranscodeService;
import org.springframework.stereotype.Service;

import java.io.IOException;

@Service
public class ExerciseVideoHandler implements VideoJobHandler {

    private final ExerciseVideoService exerciseVideoService;
    private final BlockVideoNotifier blockVideoNotifier;
    private final VideoTranscodeService videoTranscodeService;

    public ExerciseVideoHandler(ExerciseVideoService exerciseVideoService,
                                BlockVideoNotifier blockVideoNotifier,
                                VideoTranscodeService videoTranscodeService){
        this.exerciseVideoService = exerciseVideoService;
        this.blockVideoNotifier = blockVideoNotifier;
        this.videoTranscodeService = videoTranscodeService;
    }

    @Override
    public VideoUploadType getType() {
        return VideoUploadType.EXERCISE;
    }

    @Override
    public void validate(VideoUpload job) {
        exerciseVideoService.validateVideoUpload(require(job));
    }


    @Override
    public void process(VideoUpload job) throws IOException {
        videoTranscodeService.transcodeExerciseVideo(require(job));
    }

    @Override
    public void markFailed(Long jobId, String failureReason) {
        exerciseVideoService.markFailed(jobId, failureReason);
    }


    @Override
    public ProcessingAttemptClaim claimAttempts(Long jobId, int maxAttempts) {
        return exerciseVideoService.claimProcessingAttempt(jobId, maxAttempts);
    }

    @Override
    public void broadcastFailed(Long jobId) {
        blockVideoNotifier.broadcastFailed(jobId);
    }

    private ExerciseVideoUpload require(VideoUpload job){
        if(job instanceof ExerciseVideoUpload ex) return ex;
        throw new VideoUploadException("Expects a Exercise video, found : " + job.getType());
    }
}
