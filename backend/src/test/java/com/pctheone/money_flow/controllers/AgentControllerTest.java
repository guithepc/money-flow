package com.pctheone.money_flow.controllers;

import com.pctheone.money_flow.dto.CaptureResponseDTO;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.OperationTypeEnum;
import com.pctheone.money_flow.services.WebOnboardingService;
import com.pctheone.money_flow.services.agent.AgentService;
import com.pctheone.money_flow.services.capture.VoiceTranscriptionService;
import com.pctheone.money_flow.services.capture.VoiceUsageService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public class AgentControllerTest {

    private static final int OWNER_ID = 7;
    private static final byte[] AUDIO = {1, 2, 3};
    private static final LocalDate SERVER_TODAY = LocalDate.of(2026, 12, 5);

    AgentService agentService;
    VoiceTranscriptionService transcriptionService;
    VoiceUsageService usageService;
    WebOnboardingService onboardingService;
    AgentController controller;
    MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        agentService = Mockito.mock(AgentService.class);
        transcriptionService = Mockito.mock(VoiceTranscriptionService.class);
        usageService = Mockito.mock(VoiceUsageService.class);
        onboardingService = Mockito.mock(WebOnboardingService.class);
        Mockito.when(usageService.consumeText(OWNER_ID)).thenReturn(new VoiceUsageService.Quota(1, 100));
        Mockito.when(usageService.consume(OWNER_ID)).thenReturn(new VoiceUsageService.Quota(3, 20));

        controller = new AgentController();
        controller.agentService = agentService;
        controller.voiceTranscriptionService = transcriptionService;
        controller.voiceUsageService = usageService;
        controller.webOnboardingService = onboardingService;
        controller.clock = Clock.fixed(SERVER_TODAY.atTime(12, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(OWNER_ID, null, List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void typedQuestionIsAnsweredWithHistoryAndThePhonesDate() throws Exception {
        Mockito.when(agentService.ask(ArgumentMatchers.eq(OWNER_ID), ArgumentMatchers.eq("e no mês passado?"), ArgumentMatchers.anyList(),
                ArgumentMatchers.eq(LocalDate.of(2026, 12, 4)), ArgumentMatchers.eq("pt")))
                .thenReturn(new AgentService.Reply("Em novembro você gastou R$ 900,00.", List.of(), List.of("spending_summary")));

        mockMvc.perform(post("/api/agent/text").contentType(MediaType.APPLICATION_JSON).content("""
                        {"text": " e no mês passado? ", "today": "2026-12-04", "language": "pt",
                         "history": [{"role": "USER", "text": "quanto gastei este mês?"}, {"role": "ASSISTANT", "text": "R$ 120,00."}]}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ANSWERED"))
                .andExpect(jsonPath("$.answer").value("Em novembro você gastou R$ 900,00."))
                .andExpect(jsonPath("$.transactions").isEmpty())
                .andExpect(jsonPath("$.remainingToday").value(99));
        Mockito.verify(agentService).ask(ArgumentMatchers.eq(OWNER_ID), ArgumentMatchers.any(),
                ArgumentMatchers.argThat(history -> history.size() == 2 && history.get(1).role() == AgentService.Role.ASSISTANT),
                ArgumentMatchers.any(), ArgumentMatchers.any());
        Mockito.verifyNoInteractions(onboardingService);
    }

    @Test
    void voiceStatementRegistersAndFinishesOnboarding() throws Exception {
        Mockito.when(transcriptionService.transcribe(AUDIO, ".mp4")).thenReturn("gastei 25 no mercado");
        Mockito.when(agentService.ask(ArgumentMatchers.eq(OWNER_ID), ArgumentMatchers.eq("gastei 25 no mercado"), ArgumentMatchers.anyList(),
                ArgumentMatchers.eq(SERVER_TODAY), ArgumentMatchers.isNull()))
                .thenReturn(new AgentService.Reply("Registrei R$ 25,00 em Mercado no Nubank.", List.of(new CaptureResponseDTO.Transaction(
                        55, OperationTypeEnum.EXPENSE, new BigDecimal("25"), CurrencyEnum.BRL, "Nubank", "Mercado", new BigDecimal("475"))),
                        List.of("register_transaction")));

        mockMvc.perform(multipart("/api/agent/voice").file(new MockMultipartFile("audio", "note.mp4", "audio/mp4", AUDIO))
                        .param("history", "not json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transcription").value("gastei 25 no mercado"))
                .andExpect(jsonPath("$.transactions[0].id").value(55))
                .andExpect(jsonPath("$.transactions[0].category").value("Mercado"))
                .andExpect(jsonPath("$.remainingToday").value(17));
        Mockito.verify(onboardingService).transactionRegistered(OWNER_ID);
    }

    @Test
    void silentVoiceNoteIsNotUnderstoodWithoutCallingTheAgent() throws Exception {
        Mockito.when(transcriptionService.transcribe(AUDIO, ".webm")).thenReturn("  ");

        mockMvc.perform(multipart("/api/agent/voice").file(new MockMultipartFile("audio", "note.webm", "audio/webm;codecs=opus", AUDIO)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOT_UNDERSTOOD"));
        Mockito.verifyNoInteractions(agentService);
    }

    @Test
    void overTheDailyLimitNeverCallsOpenAI() throws Exception {
        Mockito.when(usageService.consumeText(OWNER_ID)).thenReturn(new VoiceUsageService.Quota(101, 100));
        Mockito.when(usageService.consume(OWNER_ID)).thenReturn(new VoiceUsageService.Quota(21, 20));

        mockMvc.perform(post("/api/agent/text").contentType(MediaType.APPLICATION_JSON).content("{\"text\": \"oi\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value("LIMIT_REACHED"));
        mockMvc.perform(multipart("/api/agent/voice").file(new MockMultipartFile("audio", "note.mp4", "audio/mp4", AUDIO)))
                .andExpect(status().isTooManyRequests());
        Mockito.verifyNoInteractions(agentService, transcriptionService);
    }

    @Test
    void blankTooLongTextOrUnknownAudioIsRejected() throws Exception {
        mockMvc.perform(post("/api/agent/text").contentType(MediaType.APPLICATION_JSON).content("{\"text\": \" \"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/agent/text").contentType(MediaType.APPLICATION_JSON).content("{\"text\": \"" + "a".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(multipart("/api/agent/voice").file(new MockMultipartFile("audio", "x.flac", "audio/flac", AUDIO)))
                .andExpect(status().isUnsupportedMediaType());
        Mockito.verifyNoInteractions(agentService, usageService);
    }

    @Test
    void interruptedTurnStillReturnsWhatWasRegistered() throws Exception {
        Mockito.when(agentService.ask(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any()))
                .thenReturn(new AgentService.Reply(null, List.of(new CaptureResponseDTO.Transaction(
                        56, OperationTypeEnum.EXPENSE, new BigDecimal("40"), CurrencyEnum.BRL, "Nubank", "Casa", new BigDecimal("460"))),
                        List.of("register_transaction"), true));

        mockMvc.perform(post("/api/agent/text").contentType(MediaType.APPLICATION_JSON).content("{\"text\": \"paguei 40 de luz\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INTERRUPTED"))
                .andExpect(jsonPath("$.transactions[0].id").value(56));
        Mockito.verify(onboardingService).transactionRegistered(OWNER_ID);
    }

    @Test
    void openAIFailureIsABadGateway() throws Exception {
        Mockito.when(agentService.ask(ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any(), ArgumentMatchers.any()))
                .thenThrow(new RuntimeException("timeout"));

        mockMvc.perform(post("/api/agent/text").contentType(MediaType.APPLICATION_JSON).content("{\"text\": \"oi\"}"))
                .andExpect(status().isBadGateway());
    }

    @Test
    void clientDateMoreThanADayOffIsIgnored() {
        Assertions.assertEquals(SERVER_TODAY, controller.today("2026-01-01"));
        Assertions.assertEquals(SERVER_TODAY, controller.today("ontem"));
        Assertions.assertEquals(SERVER_TODAY, controller.today(null));
        Assertions.assertEquals(LocalDate.of(2026, 12, 6), controller.today("2026-12-06"));
    }
}
