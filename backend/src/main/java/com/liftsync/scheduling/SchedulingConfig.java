package com.liftsync.scheduling;

import com.liftsync.config.interceptor.ratelimit.RateLimiterInterceptor;
import com.liftsync.model.log.LogReason;
import com.liftsync.service.log.SystemLogService;
import com.liftsync.service.user.UserService;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import com.liftsync.util.EnvironmentUtil;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneOffset;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class SchedulingConfig {

    private final BlockAutomation blockAutomation;
    private final QuestionnaireAutomation questionnaireAutomation;
    private final TokenCleanup tokenCleanup;
    private final EnvironmentUtil environmentUtil;
    private final RateLimiterInterceptor rateLimiterInterceptor;
    private final AccountDeletion accountDeletion;
    private final SystemLogService systemLogService;
    private final UserService userService;

    public SchedulingConfig(BlockAutomation blockAutomation,
                            QuestionnaireAutomation questionnaireAutomation,
                            TokenCleanup tokenCleanup,
                            EnvironmentUtil environmentUtil,
                            RateLimiterInterceptor rateLimiterInterceptor,
                            AccountDeletion accountDeletion,
                            SystemLogService systemLogService,
                            UserService userService) {

        this.blockAutomation = blockAutomation;
        this.questionnaireAutomation = questionnaireAutomation;
        this.tokenCleanup = tokenCleanup;
        this.environmentUtil = environmentUtil;
        this.rateLimiterInterceptor = rateLimiterInterceptor;
        this.accountDeletion = accountDeletion;
        this.systemLogService = systemLogService;
        this.userService = userService;
    }

    /**
     * Runs every UTC midnight.
     * Exclude a certain pattern (e.x: WEEK AUTOMATION)
     */
    @Scheduled(cron = "0 0 0 * * ?", zone = "UTC")
    public void runMidnightAutomation(){
        LocalDate today = LocalDate.now(ZoneOffset.UTC);

        if(today.getDayOfWeek() == DayOfWeek.FRIDAY){
            runOnItsOwn("cloneCurrentWeeksForAllAthletes", blockAutomation::cloneCurrentWeeksForAllAthletes);
        }

        runOnItsOwn("processSchedules", questionnaireAutomation::processSchedules);
        runOnItsOwn("setInactiveRoutines", blockAutomation::setInactiveRoutines);
    }

    private void runOnItsOwn(String job, Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            systemLogService.error(LogReason.SCHEDULED_JOB, SchedulingConfig.class,
                    "Midnight job {} failed: {}", job, e.getMessage(), e);
        }
    }

    @Scheduled(cron = "0 * * * * ?", zone = "UTC")
    public void createScheduledBlocks() {
        blockAutomation.createBlocksScheduled();
    }

    @Scheduled(cron = "0 0 3 * * ?", zone = "UTC")
    public void setInactiveQuestionnaires() {
        questionnaireAutomation.setInactiveQuestionnaires();
    }


    @Scheduled(cron = "0 0 4 * * ?", zone = "UTC")
    public void purgeExpiredRefreshTokens() {
        tokenCleanup.purgeExpiredRefreshTokens();
    }

    @Scheduled(fixedRate = 60_000) //Each 60s clean
    public void rateLimiterEvictor(){
        rateLimiterInterceptor.evictIdleLimiters();
        userService.evictIdleRecoveryLimits();
    }

    @Scheduled(fixedRate = 60_000)
    public void deleteDueAccounts() {
        accountDeletion.deleteDueAccounts();
    }

    public void runAllAutomations() {
        if(environmentUtil.isDevelopment()){
            blockAutomation.cloneCurrentWeeksForAllAthletes();
            blockAutomation.createBlocksScheduled();
            questionnaireAutomation.processSchedules();
            blockAutomation.setInactiveRoutines();
            questionnaireAutomation.setInactiveQuestionnaires();
            tokenCleanup.purgeExpiredRefreshTokens();
            accountDeletion.deleteDueAccounts();
        }

    }

}
