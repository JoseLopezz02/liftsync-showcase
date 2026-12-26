package com.liftsync.scheduling;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.liftsync.config.interceptor.ratelimit.RateLimiterInterceptor;
import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;
import com.liftsync.service.user.UserService;
import com.liftsync.util.EnvironmentUtil;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SchedulingConfigTest {

    private final BlockAutomation blockAutomation = mock(BlockAutomation.class);
    private final QuestionnaireAutomation questionnaireAutomation = mock(QuestionnaireAutomation.class);
    private final SystemLogService systemLogService = mock(SystemLogService.class);

    private final SchedulingConfig schedulingConfig = new SchedulingConfig(
            blockAutomation,
            questionnaireAutomation,
            mock(TokenCleanup.class),
            mock(EnvironmentUtil.class),
            mock(RateLimiterInterceptor.class),
            mock(AccountDeletion.class),
            systemLogService,
            mock(UserService.class));

    @Test
    @DisplayName("A midnight job that throws is logged and the job after it still runs")
    void runMidnightAutomation_whenAJobThrows_thenTheNextStillRuns() {
        doThrow(new IllegalStateException("db down")).when(questionnaireAutomation).processSchedules();

        schedulingConfig.runMidnightAutomation();

        verify(blockAutomation).setInactiveRoutines();
        verify(systemLogService).error(eq(LogReason.SCHEDULED_JOB), eq(SchedulingConfig.class), anyString(),
                eq("processSchedules"), eq("db down"), any());
    }
}
