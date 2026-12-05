package com.pctheone.money_flow.controllers;

import com.pctheone.money_flow.enums.OperationTypeEnum;
import com.pctheone.money_flow.services.statementimport.StatementImportService;
import com.pctheone.money_flow.services.statementimport.StatementParseException;
import com.pctheone.money_flow.services.capture.VoiceUsageService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public class StatementImportControllerTest {

    private static final int OWNER_ID = 7;

    StatementImportService service;
    VoiceUsageService usageService;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = Mockito.mock(StatementImportService.class);
        usageService = Mockito.mock(VoiceUsageService.class);
        StatementImportController controller = new StatementImportController();
        controller.statementImportService = service;
        controller.voiceUsageService = usageService;
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(OWNER_ID, null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void unreadableFileIs422WithACodeThePwaTranslates() throws Exception {
        Mockito.when(service.upload(ArgumentMatchers.eq(OWNER_ID), ArgumentMatchers.eq(3), ArgumentMatchers.any()))
                .thenThrow(new StatementParseException(StatementParseException.Code.UNSUPPORTED, "Unrecognised file"));

        mockMvc.perform(multipart("/api/imports").file(new MockMultipartFile("file", "x.csv", "text/csv", "a,b\n1,2".getBytes(StandardCharsets.UTF_8))).param("accountId", "3"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("UNSUPPORTED"));
    }

    //---- A PDF costs a model call: over the daily quota it is refused before the model is called.
    @Test
    void pdfOverTheDailyQuotaIsRefused() throws Exception {
        Mockito.when(usageService.consumeText(OWNER_ID)).thenReturn(new VoiceUsageService.Quota(101, 100));

        mockMvc.perform(multipart("/api/imports").file(new MockMultipartFile("file", "x.pdf", "application/pdf", "%PDF-1.7 fake statement".getBytes(StandardCharsets.US_ASCII))).param("accountId", "3"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.error").value("LIMIT_REACHED"));
        Mockito.verify(service, Mockito.never()).upload(ArgumentMatchers.anyInt(), ArgumentMatchers.anyInt(), ArgumentMatchers.any());
    }

    @Test
    void csvDoesNotSpendTheQuota() throws Exception {
        mockMvc.perform(multipart("/api/imports").file(new MockMultipartFile("file", "x.csv", "text/csv", "date,title,amount\n2024-01-01,x,1".getBytes(StandardCharsets.UTF_8))).param("accountId", "3"))
                .andExpect(status().isOk());
        Mockito.verify(usageService, Mockito.never()).consumeText(ArgumentMatchers.anyInt());
    }

    @Test
    void answerRemembersByDefault() throws Exception {
        mockMvc.perform(post("/api/imports/5/answers").contentType(MediaType.APPLICATION_JSON).content("{\"merchantKey\": \"PINGO DOCE\", \"operationType\": \"EXPENSE\", \"categoryId\": 2}"))
                .andExpect(status().isOk());
        Mockito.verify(service).answer(OWNER_ID, 5, "PINGO DOCE", OperationTypeEnum.EXPENSE, 2, false, true);
    }

    @Test
    void answerWithoutDirectionIsRejected() throws Exception {
        mockMvc.perform(post("/api/imports/5/answers").contentType(MediaType.APPLICATION_JSON).content("{\"merchantKey\": \"PINGO DOCE\", \"categoryId\": 2}"))
                .andExpect(status().isBadRequest());
    }

    //---- A foreign or wrong account is refused before the quota is spent.
    @Test
    void accountIsCheckedBeforeTheQuota() throws Exception {
        Mockito.doThrow(new ResponseStatusException(HttpStatus.FORBIDDEN)).when(service).checkAccount(OWNER_ID, 99);

        mockMvc.perform(multipart("/api/imports").file(new MockMultipartFile("file", "x.pdf", "application/pdf", "%PDF-1.7 fake statement".getBytes(StandardCharsets.US_ASCII))).param("accountId", "99"))
                .andExpect(status().isForbidden());
        Mockito.verify(usageService, Mockito.never()).consumeText(ArgumentMatchers.anyInt());
    }

    @Test
    void confirmWithoutBodyNeitherForcesNorAligns() throws Exception {
        mockMvc.perform(post("/api/imports/5/confirm")).andExpect(status().isOk());
        Mockito.verify(service).confirm(OWNER_ID, 5, false, false);
    }
}
