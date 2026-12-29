package com.whut.training.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/** Bounded executors keep slow external OJ calls away from servlet and common-pool threads. */
@Configuration
public class AsyncExecutionConfig {

    @Bean
    public ThreadPoolTaskExecutor platformDetailExecutor() {
        return executor("platform-detail-", 2, 16);
    }

    @Bean
    public ThreadPoolTaskExecutor platformStatisticsExecutor() {
        return executor("platform-stats-", 2, 40);
    }

    @Bean
    public ThreadPoolTaskExecutor codeforcesBackgroundExecutor() {
        return executor("cf-profile-", 2, 40);
    }

    @Bean
    public ThreadPoolTaskExecutor dailyCheckInExecutor() {
        return executor("daily-checkin-", 2, 100);
    }

    @Bean
    public ThreadPoolTaskExecutor contestFetchExecutor() {
        return executor("contest-fetch-", 4, 16);
    }

    @Bean
    public ThreadPoolTaskExecutor opsExecutor() {
        return executor("ops-", 2, 4);
    }

    private ThreadPoolTaskExecutor executor(String prefix, int workers, int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(workers);
        executor.setMaxPoolSize(workers);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix(prefix);
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        return executor;
    }
}
