package com.datagate.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
public class TaskMetrics {

    private final MeterRegistry registry;

    public TaskMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void received() {
        counter("received", null).increment();
    }

    public void outcome(String outcome, String category) {
        counter(outcome, category).increment();
    }

    public void parse(long millis, boolean success) {
        Timer.builder("datagate.parse.duration")
                .tag("result", success ? "success" : "failure")
                .register(registry)
                .record(Math.max(0, millis), TimeUnit.MILLISECONDS);
    }

    public void execution(long millis, boolean success) {
        Timer.builder("datagate.execution.duration")
                .tag("result", success ? "success" : "failure")
                .register(registry)
                .record(Math.max(0, millis), TimeUnit.MILLISECONDS);
    }

    public void credits(long amount) {
        DistributionSummary.builder("datagate.credits.actual")
                .register(registry)
                .record(amount);
    }

    private Counter counter(String outcome, String category) {
        return Counter.builder("datagate.tasks.total")
                .tags("outcome", outcome, "category", category == null ? "none" : category)
                .register(registry);
    }
}
