package com.datagate.domain;

public record RiskDecision(RiskLevel level, FailureCategory failureCategory, String reason) {

    public static RiskDecision allow() {
        return new RiskDecision(RiskLevel.ALLOW, null, null);
    }

    public static RiskDecision suspend(String reason) {
        return new RiskDecision(RiskLevel.SUSPEND, null, reason);
    }

    public static RiskDecision block(FailureCategory category, String reason) {
        return new RiskDecision(RiskLevel.BLOCK, category, reason);
    }
}
