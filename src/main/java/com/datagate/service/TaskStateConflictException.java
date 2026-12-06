package com.datagate.service;

public class TaskStateConflictException extends RuntimeException {

    public TaskStateConflictException(String taskId) {
        super("任务状态已被并发修改: " + taskId);
    }
}
