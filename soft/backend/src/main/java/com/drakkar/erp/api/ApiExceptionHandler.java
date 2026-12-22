package com.drakkar.erp.api;

import com.drakkar.erp.dto.ApiModels;
import com.drakkar.erp.shared.DomainException;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.sql.SQLException;
import java.time.Instant;
import java.util.stream.Collectors;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(DomainException.class)
    public ResponseEntity<ApiModels.ErrorResponse> domain(DomainException exception) {
        return ResponseEntity.status(exception.status()).body(
                new ApiModels.ErrorResponse(exception.code(), exception.getMessage(), Instant.now()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiModels.ErrorResponse> validation(MethodArgumentNotValidException exception) {
        String message = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return ResponseEntity.badRequest().body(new ApiModels.ErrorResponse(
                "VALIDATION_ERROR", message.isBlank() ? "Некорректные данные" : message, Instant.now()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiModels.ErrorResponse> unreadable(HttpMessageNotReadableException exception) {
        return ResponseEntity.badRequest().body(new ApiModels.ErrorResponse(
                "VALIDATION_ERROR", "Некорректный формат запроса", Instant.now()));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiModels.ErrorResponse> database(DataAccessException exception) {
        String state = sqlState(exception);
        if (state != null && (state.startsWith("23") || state.startsWith("40") || state.equals("P0001"))) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(new ApiModels.ErrorResponse(
                    "DATABASE_INVARIANT",
                    "Операция отклонена ограничением целостности базы данных",
                    Instant.now()));
        }
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new ApiModels.ErrorResponse(
                "DATABASE_UNAVAILABLE",
                "Сервис временно недоступен, повторите действие позже",
                Instant.now()));
    }

    private String sqlState(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return null;
    }
}
