package com.datagate.domain;

public record TaskCommand(
        String idempotencyKey,
        CallerContext caller,
        String scene,
        String intentText,
        FaultProfile faultProfile
) {
}
