package com.datagate.domain;

import java.util.Objects;

public record CallerContext(String userId, Role role, String deptId) {

    public CallerContext {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(deptId, "deptId");
    }

    public String budgetKey() {
        return deptId + ":" + role.name();
    }
}
