package com.liftsync.messaging.video;


public record ProcessingAttemptClaim(ProcessAttemptStatus status, int attemptNumber) {

    public static ProcessingAttemptClaim claimed(int attemptNumber) {
        return new ProcessingAttemptClaim(ProcessAttemptStatus.CLAIMED, attemptNumber);
    }

    public static ProcessingAttemptClaim exhausted(int attemptNumber) {
        return new ProcessingAttemptClaim(ProcessAttemptStatus.EXHAUSTED, attemptNumber);
    }

    public static ProcessingAttemptClaim obsolete() {
        return new ProcessingAttemptClaim(ProcessAttemptStatus.OBSOLETE, 0);
    }
}
