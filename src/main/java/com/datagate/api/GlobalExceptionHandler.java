package com.datagate.api;

import com.datagate.auth.UnauthorizedException;
import com.datagate.service.BadRequestException;
import com.datagate.service.ConflictException;
import com.datagate.service.ExecutionTimeoutException;
import com.datagate.service.ResourceNotFoundException;
import com.datagate.service.TaskStateConflictException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ApiError> unauthorized(UnauthorizedException exception) {
        return response(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", exception.getMessage());
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiError> notFound(ResourceNotFoundException exception) {
        return response(HttpStatus.NOT_FOUND, "NOT_FOUND", exception.getMessage());
    }

    @ExceptionHandler({ConflictException.class, TaskStateConflictException.class})
    public ResponseEntity<ApiError> conflict(RuntimeException exception) {
        return response(HttpStatus.CONFLICT, "CONFLICT", exception.getMessage());
    }

    @ExceptionHandler(ExecutionTimeoutException.class)
    public ResponseEntity<ApiError> timeout(ExecutionTimeoutException exception) {
        return response(HttpStatus.GATEWAY_TIMEOUT, "EXECUTION_TIMEOUT", exception.getMessage());
    }

    @ExceptionHandler({BadRequestException.class, MethodArgumentNotValidException.class})
    public ResponseEntity<ApiError> badRequest(Exception exception) {
        String message = exception.getMessage();
        if (exception instanceof MethodArgumentNotValidException validation && validation.getBindingResult()
                .getFieldError() != null) {
            message = validation.getBindingResult().getFieldError().getField() + " "
                    + validation.getBindingResult().getFieldError().getDefaultMessage();
        }
        return response(HttpStatus.BAD_REQUEST, "BAD_REQUEST", message);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpected(Exception exception) {
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", exception.getMessage());
    }

    private ResponseEntity<ApiError> response(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ApiError(code, message, null));
    }
}
