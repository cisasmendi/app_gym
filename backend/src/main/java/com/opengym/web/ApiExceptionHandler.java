package com.opengym.web;

import java.util.Map;

import com.opengym.tenancy.TenantContext;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(TenantContext.ForbiddenException.class)
    public ResponseEntity<Map<String, String>> forbidden(TenantContext.ForbiddenException error) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", "forbidden", "message", error.getMessage()));
    }
}
