package com.datagate.service;

public class ExecutionTimeoutException extends RuntimeException {

    public ExecutionTimeoutException(String message) {
        super(message);
    }
}
