package com.datagate.eval;

import com.datagate.domain.FailureCategory;
import com.datagate.domain.FaultProfile;
import com.datagate.domain.Role;
import com.datagate.domain.TaskState;

public record EvalCase(
        String name,
        FaultProfile profile,
        Role role,
        String dept,
        String intent,
        TaskState expectedState,
        FailureCategory expectedCategory,
        String decision,
        Long resetBudgetTo
) {
}
