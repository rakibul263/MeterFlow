package com.meterflow.shared.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * Provides the default executor used by Spring {@code @Async} methods and therefore by
 * {@code @ApplicationModuleListener} event handlers.
 *
 * <p>The bean is explicitly named {@code taskExecutor} because the presence of the billing
 * batch executor makes the {@code TaskExecutor} type ambiguous. Without this name Spring's
 * async support silently falls back to an unbounded {@code SimpleAsyncTaskExecutor}.</p>
 */
@Configuration(proxyBeanMethods = false)
public class AsyncExecutionConfig {

    @Bean(name = "taskExecutor")
    @Primary
    public ThreadPoolTaskExecutor taskExecutor(MeterFlowAsyncProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.corePoolSize());
        executor.setMaxPoolSize(properties.maxPoolSize());
        executor.setQueueCapacity(properties.queueCapacity());
        executor.setThreadNamePrefix(properties.threadNamePrefix());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(properties.awaitTerminationSeconds());
        // Apply backpressure to the publisher instead of rejecting event handlers when the queue
        // is full; rejected publications would otherwise become an incomplete-event backlog.
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        executor.initialize();
        return executor;
    }
}
