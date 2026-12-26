package com.liftsync.scheduling;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.liftsync.model.log.LogReason;
import com.liftsync.service.auth.TokenService;
import com.liftsync.service.log.SystemLogService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;


@ExtendWith(MockitoExtension.class)
class TokenCleanupTest {

    private static final int BATCH_SIZE = 1_000;

    @Mock
    private TokenService tokenService;

    @Mock
    private SystemLogService systemLogService;

    @InjectMocks
    private TokenCleanup tokenCleanup;

    @Test
    @DisplayName("an empty first batch stops immediately and logs nothing")
    void nothingToPurge() {
        when(tokenService.deleteExpiredRefreshTokens(BATCH_SIZE)).thenReturn(0);

        tokenCleanup.purgeExpiredRefreshTokens();

        verify(tokenService, times(1)).deleteExpiredRefreshTokens(BATCH_SIZE);
        verifyNoMoreInteractions(tokenService);
        verify(systemLogService, never()).warn(any(), any(), anyString(), any(), any());
    }

    @Test
    @DisplayName("keeps batching while batches come back full, and stops on the first short one")
    void loopsUntilShortBatch() {
        when(tokenService.deleteExpiredRefreshTokens(BATCH_SIZE))
                .thenReturn(BATCH_SIZE)
                .thenReturn(BATCH_SIZE)
                .thenReturn(17);

        tokenCleanup.purgeExpiredRefreshTokens();

        verify(tokenService, times(3)).deleteExpiredRefreshTokens(BATCH_SIZE);
        verifyNoMoreInteractions(tokenService);
        verify(systemLogService, never()).warn(any(), any(), anyString(), any(), any());
    }

    @Test
    @DisplayName("a backlog that never runs short gives up at the ceiling and warns")
    void stopsAtBatchCeiling() {
        when(tokenService.deleteExpiredRefreshTokens(anyInt())).thenReturn(BATCH_SIZE);

        tokenCleanup.purgeExpiredRefreshTokens();

        // Bounded, not unbounded: the run ends even though the table still has rows.
        verify(tokenService, times(500)).deleteExpiredRefreshTokens(BATCH_SIZE);
        verify(systemLogService).warn(eq(LogReason.SCHEDULED_JOB), any(), anyString(), any(), any());
    }
}
