package com.liftsync.messaging.video.handler;

import com.liftsync.messaging.video.ProcessingAttemptClaim;
import com.liftsync.messaging.video.VideoUpload;
import com.liftsync.messaging.video.VideoUploadType;

/**
 * The domain half of a video job. The listener owns the queue protocol - retry,
 * dead-letter, attempt exhaustion - and delegates every step that needs to know
 * which kind of video this is.
 *
 * <p>Deliberately not parameterised on the payload: the registry keys handlers by
 * {@link #getType()}, so a map lookup erases any type argument anyway and the
 * "safety" would cost an unchecked cast at every call site. Each implementation
 * narrows the payload itself instead.
 *
 * <p>There is no broadcastReady counterpart: on failure the listener has a
 * protocol decision to make first, on success it has none, so the whole happy
 * path stays inside {@link #process}.
 */
public interface VideoJobHandler {

    VideoUploadType getType();

    void validate(VideoUpload job);

    void process(VideoUpload job) throws Exception;

    void markFailed(Long jobId, String failureReason);

    ProcessingAttemptClaim claimAttempts(Long jobId, int maxAttempts);

    void broadcastFailed(Long jobId);
}
