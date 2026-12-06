package com.datagate.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

@Configuration
public class ExecutorConfig {

    @Bean(name = "aiExecutor", destroyMethod = "shutdown")
    public ExecutorService aiExecutor(DataGateProperties properties) {
        return Executors.newFixedThreadPool(properties.aiPoolSize(), named("ai-parse"));
    }

    @Bean(name = "queryExecutor", destroyMethod = "shutdown")
    public ExecutorService queryExecutor(DataGateProperties properties) {
        return Executors.newFixedThreadPool(properties.queryPoolSize(), named("controlled-query"));
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    private ThreadFactory named(String prefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}
