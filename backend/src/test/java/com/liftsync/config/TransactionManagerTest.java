package com.liftsync.config;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class TransactionManagerTest {

    private final SystemLogService systemLogService = mock(SystemLogService.class);
    private final TransactionManager transactionManager = new TransactionManager(systemLogService);

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    @DisplayName("A task that fails after the commit is logged, and the tasks after it still run")
    void runAfterCommit_whenATaskThrows_thenLoggedAndTheNextRuns() {
        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        List<String> ran = new ArrayList<>();

        transactionManager.runAfterCommit(() -> {
            throw new IllegalStateException("redis down");
        });
        transactionManager.runAfterCommit(() -> ran.add("email"));

        List<TransactionSynchronization> registered = TransactionSynchronizationManager.getSynchronizations();
        assertThatCode(() -> TransactionSynchronizationUtils.invokeAfterCommit(registered)).doesNotThrowAnyException();

        assertThat(ran).containsExactly("email");
        verify(systemLogService).error(eq(LogReason.AFTER_COMMIT), eq(TransactionManager.class), anyString(),
                eq("redis down"), any());
    }

    @Test
    @DisplayName("Without a transaction a failing task is logged instead of reaching the caller")
    void runAfterCommit_withoutTransaction_whenTaskThrows_thenLogged() {
        assertThatCode(() -> transactionManager.runAfterCommit(() -> {
            throw new IllegalStateException("redis down");
        })).doesNotThrowAnyException();

        verify(systemLogService).error(eq(LogReason.AFTER_COMMIT), eq(TransactionManager.class), anyString(),
                eq("redis down"), any());
    }
}
