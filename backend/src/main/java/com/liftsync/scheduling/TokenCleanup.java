package com.liftsync.scheduling;

import com.liftsync.model.log.LogReason;
import com.liftsync.service.auth.TokenService;
import com.liftsync.service.log.SystemLogService;

import org.springframework.stereotype.Service;


@Service
public class TokenCleanup {

    /** Rows per transaction. Small enough that a batch never holds locks for long. */
    private static final int BATCH_SIZE = 1_000;

    /** Ceiling on batches per run, so this can never become an unbounded loop. */
    private static final int MAX_BATCHES = 500;

    private final TokenService tokenService;
    private final SystemLogService systemLogService;

    public TokenCleanup(TokenService tokenService, SystemLogService systemLogService) {
        this.tokenService = tokenService;
        this.systemLogService = systemLogService;
    }

    public void purgeExpiredRefreshTokens() {
        int totalDeleted = 0;

        for (int batch = 0; batch < MAX_BATCHES; batch++) {
            int deleted = tokenService.deleteExpiredRefreshTokens(BATCH_SIZE);
            totalDeleted += deleted;

            // A short batch means the table has nothing older left to remove.
            if (deleted < BATCH_SIZE) {
                return;
            }
        }

        systemLogService.warn(
                LogReason.SCHEDULED_JOB,
                TokenCleanup.class,
                "Expired refresh token purge hit the batch ceiling: deleted={} in {} batches, more remain",
                totalDeleted,
                MAX_BATCHES
        );
    }
}
