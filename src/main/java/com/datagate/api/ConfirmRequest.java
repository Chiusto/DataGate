package com.datagate.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ConfirmRequest(
        @NotBlank @Size(max = 16) String decision,
        @NotBlank @Size(max = 64) String approverId,
        @NotBlank @Size(max = 128) String callbackIdempotencyKey
) {
}
