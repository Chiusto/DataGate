package com.datagate.domain;

import java.time.Instant;

public record TaskRecord(
        String taskId,
        String idempotencyKey,
        String requestFingerprint,
        String userId,
        Role role,
        String deptId,
        String scene,
        String rawIntent,
        FaultProfile faultProfile,
        String structuredIntentJson,
        TaskState state,
        FailureCategory failureCategory,
        String failureDetail,
        RiskLevel riskLevel,
        String resultJson,
        boolean redactionApplied,
        long estimatedCredits,
        long actualCredits,
        String confirmationTicket,
        Instant createdAt,
        Instant updatedAt,
        int version
) {

    public CallerContext caller() {
        return new CallerContext(userId, role, deptId);
    }

    public Builder toBuilder() {
        return new Builder(this);
    }

    public static final class Builder {
        private String taskId;
        private String idempotencyKey;
        private String requestFingerprint;
        private String userId;
        private Role role;
        private String deptId;
        private String scene;
        private String rawIntent;
        private FaultProfile faultProfile;
        private String structuredIntentJson;
        private TaskState state;
        private FailureCategory failureCategory;
        private String failureDetail;
        private RiskLevel riskLevel;
        private String resultJson;
        private boolean redactionApplied;
        private long estimatedCredits;
        private long actualCredits;
        private String confirmationTicket;
        private Instant createdAt;
        private Instant updatedAt;
        private int version;

        private Builder(TaskRecord source) {
            this.taskId = source.taskId;
            this.idempotencyKey = source.idempotencyKey;
            this.requestFingerprint = source.requestFingerprint;
            this.userId = source.userId;
            this.role = source.role;
            this.deptId = source.deptId;
            this.scene = source.scene;
            this.rawIntent = source.rawIntent;
            this.faultProfile = source.faultProfile;
            this.structuredIntentJson = source.structuredIntentJson;
            this.state = source.state;
            this.failureCategory = source.failureCategory;
            this.failureDetail = source.failureDetail;
            this.riskLevel = source.riskLevel;
            this.resultJson = source.resultJson;
            this.redactionApplied = source.redactionApplied;
            this.estimatedCredits = source.estimatedCredits;
            this.actualCredits = source.actualCredits;
            this.confirmationTicket = source.confirmationTicket;
            this.createdAt = source.createdAt;
            this.updatedAt = source.updatedAt;
            this.version = source.version + 1;
        }

        private Builder(TaskCommand command, String taskId, String requestFingerprint, Instant now) {
            this.taskId = taskId;
            this.idempotencyKey = command.idempotencyKey();
            this.requestFingerprint = requestFingerprint;
            this.userId = command.caller().userId();
            this.role = command.caller().role();
            this.deptId = command.caller().deptId();
            this.scene = command.scene();
            this.rawIntent = command.intentText();
            this.faultProfile = command.faultProfile();
            this.state = TaskState.RECEIVED;
            this.createdAt = now;
            this.updatedAt = now;
            this.version = 0;
        }

        public static Builder newTask(TaskCommand command, String taskId, String requestFingerprint, Instant now) {
            return new Builder(command, taskId, requestFingerprint, now);
        }

        public Builder state(TaskState state) {
            this.state = state;
            return this;
        }

        public Builder structuredIntentJson(String value) {
            this.structuredIntentJson = value;
            return this;
        }

        public Builder failure(FailureCategory category, String detail) {
            this.failureCategory = category;
            this.failureDetail = detail;
            return this;
        }

        public Builder failureDetail(String value) {
            this.failureDetail = value;
            return this;
        }

        public Builder riskLevel(RiskLevel value) {
            this.riskLevel = value;
            return this;
        }

        public Builder resultJson(String value) {
            this.resultJson = value;
            return this;
        }

        public Builder redactionApplied(boolean value) {
            this.redactionApplied = value;
            return this;
        }

        public Builder estimatedCredits(long value) {
            this.estimatedCredits = value;
            return this;
        }

        public Builder actualCredits(long value) {
            this.actualCredits = value;
            return this;
        }

        public Builder confirmationTicket(String value) {
            this.confirmationTicket = value;
            return this;
        }

        public Builder updatedAt(Instant value) {
            this.updatedAt = value;
            return this;
        }

        public TaskRecord build() {
            return new TaskRecord(taskId, idempotencyKey, requestFingerprint, userId, role, deptId, scene, rawIntent,
                    faultProfile, structuredIntentJson, state, failureCategory, failureDetail, riskLevel,
                    resultJson, redactionApplied, estimatedCredits, actualCredits, confirmationTicket,
                    createdAt, updatedAt, version);
        }
    }
}
