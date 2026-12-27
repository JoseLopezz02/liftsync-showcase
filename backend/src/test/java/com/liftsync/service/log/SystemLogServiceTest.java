package com.liftsync.service.log;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import com.liftsync.model.log.LogReason;
import com.liftsync.model.log.SystemLog;
import com.liftsync.repository.log.SystemLogRepository;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SystemLogServiceTest {

    @EnableTransactionManagement
    static class RealTransactionProxies {
    }

    private final SystemLogRepository systemLogRepository = mock(SystemLogRepository.class);
    private final PlatformTransactionManager transactionManager = mock(PlatformTransactionManager.class);

    private AnnotationConfigApplicationContext context;
    private SystemLogService systemLogService;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigApplicationContext();
        context.registerBean(SystemLogRepository.class, () -> systemLogRepository);
        context.registerBean(PlatformTransactionManager.class, () -> transactionManager);
        context.register(RealTransactionProxies.class, SystemLogWriter.class, SystemLogService.class);
        context.refresh();

        systemLogService = context.getBean(SystemLogService.class);
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    @DisplayName("Storing a line opens one transaction, so an error never holds two extra connections")
    void error_opensOneTransaction() {
        systemLogService.error(LogReason.UNHANDLED_EXCEPTION, SystemLogServiceTest.class, "boom");

        verify(transactionManager, times(1)).getTransaction(any());
        verify(systemLogRepository).save(any(SystemLog.class));
    }

    @Test
    @DisplayName("When the database gives no connection, the caller doesn't find out")
    void warn_whenNoTransactionCanBeOpened_doesNotThrow() {
        when(transactionManager.getTransaction(any()))
                .thenThrow(new CannotCreateTransactionException("no connection available"));

        assertThatCode(() -> systemLogService.warn(LogReason.UNHANDLED_EXCEPTION, SystemLogServiceTest.class, "boom"))
                .doesNotThrowAnyException();
    }
}
