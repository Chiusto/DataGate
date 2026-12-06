package com.datagate.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SubmitTaskRequest(
        @NotBlank @Size(max = 128) String idempotencyKey,
        @NotBlank @Size(max = 32) String scene,
        @NotBlank @Size(max = 2000) String intent,
        String faultProfile
) {
}
