package com.pctheone.money_flow.controllers;

import com.pctheone.money_flow.dto.StatementImportDTO;
import com.pctheone.money_flow.enums.OperationTypeEnum;
import com.pctheone.money_flow.services.statementimport.StatementImportService;
import com.pctheone.money_flow.services.statementimport.StatementParseException;
import com.pctheone.money_flow.services.capture.VoiceUsageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Map;

//---- Bank statement import (PCT-118). Upload returns the review: what was understood, what's a duplicate or a
//---- transfer, and the questions grouped by merchant. Nothing is registered until /confirm.
@RestController
@RequestMapping("/api/imports")
public class StatementImportController {

    private static final Logger log = LoggerFactory.getLogger(StatementImportController.class);

    public record AnswerRequest(String merchantKey, OperationTypeEnum operationType, Integer categoryId, Boolean skip, Boolean remember) {}

    public record RowEditRequest(Integer categoryId, Boolean skip, Boolean include, Boolean remember) {}

    public record ConfirmRequest(Boolean acceptMismatch, Boolean alignBalance) {}

    @Autowired
    StatementImportService statementImportService;

    @Autowired
    VoiceUsageService voiceUsageService;

    @PostMapping
    public ResponseEntity<?> upload(@RequestParam("file") MultipartFile file, @RequestParam("accountId") Integer accountId) throws IOException {
        Integer ownerId = ownerId();
        byte[] bytes = file.getBytes();
        //---- File name and content are never logged: they identify the bank and the person.
        log.info("Statement upload from owner {} ({} bytes).", ownerId, bytes.length);
        //---- PDF and photos are read by the model: they share the daily quota of typed captures. The account is
        //---- checked first so a wrong one doesn't spend it.
        statementImportService.checkAccount(ownerId, accountId);
        if (StatementImportService.needsModel(bytes) && !voiceUsageService.consumeText(ownerId).allowed())
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("error", "LIMIT_REACHED"));
        try {
            return ResponseEntity.ok(statementImportService.upload(ownerId, accountId, bytes));
        } catch (StatementParseException e) {
            log.info("Statement from owner {} not imported: {}", ownerId, e.code());
            return ResponseEntity.unprocessableEntity().body(Map.of("error", e.code().name(), "message", e.getMessage()));
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not read the statement right now");
        }
    }

    @GetMapping("/{importId}")
    public StatementImportDTO get(@PathVariable Integer importId) {
        return statementImportService.get(ownerId(), importId);
    }

    @PostMapping("/{importId}/answers")
    public StatementImportDTO answer(@PathVariable Integer importId, @RequestBody AnswerRequest request) {
        if (request == null || request.merchantKey() == null || request.merchantKey().isBlank() || request.operationType() == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "merchantKey and operationType are required");
        return statementImportService.answer(ownerId(), importId, request.merchantKey(), request.operationType(), request.categoryId(),
                Boolean.TRUE.equals(request.skip()), !Boolean.FALSE.equals(request.remember()));
    }

    @PatchMapping("/{importId}/rows/{rowId}")
    public StatementImportDTO editRow(@PathVariable Integer importId, @PathVariable Integer rowId, @RequestBody RowEditRequest request) {
        RowEditRequest body = request == null ? new RowEditRequest(null, null, null, null) : request;
        return statementImportService.editRow(ownerId(), importId, rowId, body.categoryId(), Boolean.TRUE.equals(body.skip()),
                Boolean.TRUE.equals(body.include()), !Boolean.FALSE.equals(body.remember()));
    }

    @PostMapping("/{importId}/confirm")
    public StatementImportDTO.ConfirmResult confirm(@PathVariable Integer importId, @RequestBody(required = false) ConfirmRequest request) {
        ConfirmRequest body = request == null ? new ConfirmRequest(false, false) : request;
        return statementImportService.confirm(ownerId(), importId, Boolean.TRUE.equals(body.acceptMismatch()), Boolean.TRUE.equals(body.alignBalance()));
    }

    @DeleteMapping("/{importId}")
    public ResponseEntity<Void> discard(@PathVariable Integer importId) {
        statementImportService.discard(ownerId(), importId);
        return ResponseEntity.noContent().build();
    }

    private static Integer ownerId() {
        return (Integer) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }
}
