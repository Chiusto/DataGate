package com.datagate.api;

import com.datagate.service.BadRequestException;
import com.datagate.service.ConfirmationService;
import com.datagate.service.Decision;
import com.datagate.service.TaskView;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Locale;

@RestController
@RequestMapping("/api/v1")
public class ConfirmationController {

    private final ConfirmationService confirmationService;

    public ConfirmationController(ConfirmationService confirmationService) {
        this.confirmationService = confirmationService;
    }

    @PostMapping("/confirmations/{ticket}")
    public TaskView confirm(@PathVariable String ticket, @Valid @RequestBody ConfirmRequest request) {
        return confirmationService.confirm(ticket, decision(request.decision()), request.approverId(),
                request.callbackIdempotencyKey());
    }

    private Decision decision(String value) {
        try {
            return Decision.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException exception) {
            throw new BadRequestException("非法审批决定: " + value);
        }
    }
}
