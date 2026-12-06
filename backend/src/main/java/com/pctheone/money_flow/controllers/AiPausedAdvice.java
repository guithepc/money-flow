package com.pctheone.money_flow.controllers;

import com.pctheone.money_flow.services.ai.AiPausedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

//---- AI paused mid-request (the budget ran out between the filter and the call): same answer as AbuseGuardFilter,
//---- so the PWA shows "assistant paused" instead of a generic error.
@RestControllerAdvice
public class AiPausedAdvice {

    @ExceptionHandler(AiPausedException.class)
    public ResponseEntity<Map<String, String>> paused(AiPausedException e) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("status", "AI_PAUSED"));
    }
}
