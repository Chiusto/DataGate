package com.datagate.eval;

import com.datagate.budget.BudgetService;
import com.datagate.domain.CallerContext;
import com.datagate.domain.FaultProfile;
import com.datagate.domain.Role;
import com.datagate.domain.TaskCommand;
import com.datagate.domain.TaskState;
import com.datagate.service.ConfirmationService;
import com.datagate.service.Decision;
import com.datagate.service.TaskOrchestrator;
import com.datagate.service.TaskView;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class EvalService {

    private final TaskOrchestrator orchestrator;
    private final ConfirmationService confirmationService;
    private final BudgetService budgetService;
    private final ObjectMapper objectMapper;

    public EvalService(TaskOrchestrator orchestrator, ConfirmationService confirmationService,
                       BudgetService budgetService, ObjectMapper objectMapper) {
        this.orchestrator = orchestrator;
        this.confirmationService = confirmationService;
        this.budgetService = budgetService;
        this.objectMapper = objectMapper;
    }

    public EvalReport runAll() throws IOException {
        return run(loadCases());
    }

    public EvalReport run(List<EvalCase> cases) {
        List<EvalResult> results = new ArrayList<>();
        for (EvalCase evalCase : cases) {
            results.add(run(evalCase));
        }
        return new EvalReport(results);
    }

    public List<EvalCase> loadCases() throws IOException {
        try (InputStream stream = new ClassPathResource("eval/cases.json").getInputStream()) {
            return objectMapper.readValue(stream, new TypeReference<>() {
            });
        }
    }

    private EvalResult run(EvalCase evalCase) {
        if (evalCase.resetBudgetTo() != null) {
            budgetService.resetAccount(evalCase.dept() + ":" + evalCase.role().name(), evalCase.resetBudgetTo());
        }
        CallerContext caller = new CallerContext("eval-" + evalCase.name(), evalCase.role(), evalCase.dept());
        TaskCommand command = new TaskCommand(UUID.randomUUID().toString(), caller, "BI_QUERY",
                evalCase.intent(), evalCase.profile());
        TaskView view = orchestrator.submit(command);
        boolean suspended = view.state() == TaskState.PENDING_CONFIRMATION;
        if (suspended && evalCase.decision() != null) {
            Decision decision = Decision.valueOf(evalCase.decision());
            if (view.confirmationTicket() != null) {
                view = confirmationService.confirm(view.confirmationTicket(), decision, "eval-approver",
                        UUID.randomUUID().toString());
            }
        }
        boolean passed = view.state() == evalCase.expectedState()
                && view.failureCategory() == evalCase.expectedCategory();
        return new EvalResult(evalCase, view.state(), view.failureCategory(), suspended,
                view.cost().estimatedCredits(), view.cost().actualCredits(), view.taskId(), passed);
    }
}
