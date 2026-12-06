package com.datagate.guard;

import com.datagate.domain.FailureCategory;

public record GuardResult(boolean passed, FailureCategory category, String detail) {

    public static GuardResult pass() {
        return new GuardResult(true, null, null);
    }

    public static GuardResult fail(FailureCategory category, String detail) {
        return new GuardResult(false, category, detail);
    }
}
