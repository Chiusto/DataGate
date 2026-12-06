package com.datagate.eval;

import com.datagate.domain.FailureCategory;
import com.datagate.domain.FaultProfile;
import com.datagate.domain.TaskState;

public record EvalResult(
        EvalCase evalCase,
        TaskState actualState,
        FailureCategory actualCategory,
        boolean suspended,
        long estimatedCredits,
        long actualCredits,
        String taskId,
        boolean passed
) {
}
