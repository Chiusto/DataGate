package com.datagate.service;

import com.datagate.domain.CostSummary;
import com.datagate.domain.FailureCategory;
import com.datagate.domain.RiskLevel;
import com.datagate.domain.TaskState;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record TaskView(
        String taskId,
        TaskState state,
        FailureCategory failureCategory,
        String failureDetail,
        RiskLevel riskLevel,
        String confirmationTicket,
        List<Map<String, Object>> redactedData,
        CostSummary cost,
        boolean redactionApplied,
        Instant createdAt,
        Instant updatedAt
) {
}
