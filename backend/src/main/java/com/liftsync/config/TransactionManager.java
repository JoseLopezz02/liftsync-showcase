package com.liftsync.config;

import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * TransactionManager is a utility class that provides a method to run a task after the current transaction has been committed.
 * If there is no active transaction, the task will be executed immediately.
 */
@Component("liftSyncTransactionManager")
public class TransactionManager {

    private final SystemLogService systemLogService;

    public TransactionManager(SystemLogService systemLogService) {
        this.systemLogService = systemLogService;
    }

    public void runAfterCommit(Runnable task) {
        if (task == null) {
            return;
        }

        if (TransactionSynchronizationManager.isActualTransactionActive() &&
                TransactionSynchronizationManager.isSynchronizationActive()) {

            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            runLogged(task);
                        }
                    });
        } else {

            //run the job immediately if there is no active transaction or synchronization
            runLogged(task);

        }
    }

    // The write is already saved. A throw here would answer the request with an error, so the client
    // retries something that happened, and would skip every afterCommit registered after this one.
    private void runLogged(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            systemLogService.error(LogReason.AFTER_COMMIT, TransactionManager.class,
                    "After-commit task failed: {}", e.getMessage(), e);
        }
    }
}
