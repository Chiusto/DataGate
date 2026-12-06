package com.datagate.api;

public record ApiError(String code, String message, String taskId) {
}
