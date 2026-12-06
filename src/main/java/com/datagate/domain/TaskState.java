package com.datagate.domain;

public enum TaskState {
    RECEIVED,
    EVALUATING,
    EXECUTING,
    PENDING_CONFIRMATION,
    SUCCEEDED,
    BLOCKED,
    REJECTED,
    EXPIRED,
    FAILED;

    public boolean terminal() {
        return this == SUCCEEDED || this == BLOCKED || this == REJECTED || this == EXPIRED || this == FAILED;
    }

    public boolean canTransitionTo(TaskState next) {
        return switch (this) {
            case RECEIVED -> next == EVALUATING;
            case EVALUATING -> next == EXECUTING || next == PENDING_CONFIRMATION
                    || next == BLOCKED || next == FAILED;
            case EXECUTING -> next == SUCCEEDED || next == FAILED;
            case PENDING_CONFIRMATION -> next == EXECUTING || next == REJECTED || next == EXPIRED;
            default -> false;
        };
    }
}
