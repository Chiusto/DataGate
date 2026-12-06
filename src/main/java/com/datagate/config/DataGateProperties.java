package com.datagate.config;

import com.datagate.domain.Role;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;

@ConfigurationProperties(prefix = "datagate")
public record DataGateProperties(
        LocalDate businessDate,
        long parseTimeoutMs,
        int queryTimeoutSeconds,
        long creditsParseCost,
        long rowsPerDayPerDept,
        long scanHardLimit,
        long scanSoftLimit,
        long detailExportThreshold,
        long defaultBudget,
        Duration confirmationTtl,
        int aiPoolSize,
        int queryPoolSize,
        @DefaultValue("30000") long confirmationSweepDelayMs,
        Auth auth
) {

    public record Auth(Map<String, ApiKeyIdentity> apiKeys) {
    }

    public record ApiKeyIdentity(String userId, Role role, String deptId) {
    }
}
