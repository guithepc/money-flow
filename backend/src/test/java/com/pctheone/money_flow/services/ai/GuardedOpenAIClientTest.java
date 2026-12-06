package com.pctheone.money_flow.services.ai;

import com.openai.client.OpenAIClient;
import com.openai.core.ObjectMappers;
import com.openai.core.RequestOptions;
import com.openai.models.ChatModel;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.services.blocking.ResponseService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

public class GuardedOpenAIClientTest {

    OpenAIClient raw;
    ResponseService responses;
    AiUsageService usage;
    OpenAIClient guarded;

    @BeforeEach
    void setUp() {
        raw = Mockito.mock(OpenAIClient.class);
        responses = Mockito.mock(ResponseService.class);
        Mockito.when(raw.responses()).thenReturn(responses);
        usage = Mockito.mock(AiUsageService.class);
        Mockito.when(usage.tokenCost(ArgumentMatchers.anyString(), ArgumentMatchers.anyLong(), ArgumentMatchers.anyLong())).thenReturn(new BigDecimal("0.000123"));
        guarded = GuardedOpenAIClient.wrap(raw, usage);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(7, null, List.of()));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest("POST", "/api/agent/text")));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    static ResponseCreateParams params() {
        return ResponseCreateParams.builder().model(ChatModel.GPT_4O_MINI).input("gastei 40").build();
    }

    static Response response() throws Exception {
        return ObjectMappers.jsonMapper().readValue("""
                {"id":"resp_1","object":"response","created_at":1,"model":"gpt-4o-mini-2024-07-18","output":[],
                 "parallel_tool_calls":true,"tool_choice":"auto","tools":[],"status":"completed",
                 "usage":{"input_tokens":1200,"output_tokens":80,"total_tokens":1280,
                          "input_tokens_details":{"cached_tokens":0},"output_tokens_details":{"reasoning_tokens":0}}}
                """, Response.class);
    }

    @Test
    void everyCallIsSentWithoutStorageWithASafetyIdentifierAndATimeout() throws Exception {
        Mockito.when(responses.create(ArgumentMatchers.any(ResponseCreateParams.class), ArgumentMatchers.any(RequestOptions.class))).thenReturn(response());

        guarded.responses().create(params());

        ArgumentCaptor<ResponseCreateParams> sent = ArgumentCaptor.forClass(ResponseCreateParams.class);
        ArgumentCaptor<RequestOptions> options = ArgumentCaptor.forClass(RequestOptions.class);
        Mockito.verify(responses).create(sent.capture(), options.capture());
        Assertions.assertEquals(false, sent.getValue().store().orElseThrow());
        Assertions.assertEquals(GuardedOpenAIClient.safetyIdentifier(7), sent.getValue().safetyIdentifier().orElseThrow());
        Assertions.assertFalse(sent.getValue().safetyIdentifier().orElseThrow().contains("7@"));
        Assertions.assertEquals(Duration.ofSeconds(30), options.getValue().getTimeout().request());
    }

    @Test
    void usageIsRecordedWithOwnerFeatureModelAndTokens() throws Exception {
        Mockito.when(responses.create(ArgumentMatchers.any(ResponseCreateParams.class), ArgumentMatchers.any(RequestOptions.class))).thenReturn(response());

        guarded.responses().create(params());

        ArgumentCaptor<AiUsageService.Usage> recorded = ArgumentCaptor.forClass(AiUsageService.Usage.class);
        Mockito.verify(usage).record(recorded.capture());
        AiUsageService.Usage row = recorded.getValue();
        Assertions.assertEquals(7, row.ownerId());
        Assertions.assertEquals(AiFeature.AGENT, row.feature());
        Assertions.assertEquals("gpt-4o-mini-2024-07-18", row.model());
        Assertions.assertEquals(1200, row.inputTokens());
        Assertions.assertEquals(80, row.outputTokens());
        Assertions.assertEquals(new BigDecimal("0.000123"), row.costUsd());
        Assertions.assertTrue(row.success());
    }

    @Test
    void nothingIsSentWhileAiIsPaused() {
        Mockito.doThrow(new AiPausedException("Daily AI budget reached")).when(usage).ensureAvailable();

        Assertions.assertThrows(AiPausedException.class, () -> guarded.responses().create(params()));

        Mockito.verifyNoInteractions(responses);
        Mockito.verify(usage, Mockito.never()).record(ArgumentMatchers.any());
    }

    @Test
    void aFailedCallIsRecordedAndRethrown() {
        Mockito.when(responses.create(ArgumentMatchers.any(ResponseCreateParams.class), ArgumentMatchers.any(RequestOptions.class)))
                .thenThrow(new IllegalStateException("timeout"));

        Assertions.assertThrows(IllegalStateException.class, () -> guarded.responses().create(params()));

        ArgumentCaptor<AiUsageService.Usage> recorded = ArgumentCaptor.forClass(AiUsageService.Usage.class);
        Mockito.verify(usage).record(recorded.capture());
        Assertions.assertFalse(recorded.getValue().success());
        Assertions.assertEquals(BigDecimal.ZERO, recorded.getValue().costUsd());
    }

    @Test
    void statementsGetALongerTimeout() {
        Assertions.assertEquals(Duration.ofSeconds(180), GuardedOpenAIClient.timeoutFor(AiFeature.fromPath("/api/imports")));
        Assertions.assertEquals(Duration.ofSeconds(60), GuardedOpenAIClient.timeoutFor(AiFeature.fromPath("/api/portfolio/operations/receipt")));
    }

    @Test
    void unknownModelsArePricedHighSoTheBudgetErrsOnTheSafeSide() {
        Assertions.assertArrayEquals(new double[]{0.15, 0.60}, AiUsageService.priceOf("gpt-4o-mini-2024-07-18"));
        Assertions.assertArrayEquals(new double[]{2.50, 10.00}, AiUsageService.priceOf("gpt-4o-2024-08-06"));
        Assertions.assertArrayEquals(AiUsageService.UNKNOWN_MODEL_PRICE, AiUsageService.priceOf("some-new-model"));
    }
}
