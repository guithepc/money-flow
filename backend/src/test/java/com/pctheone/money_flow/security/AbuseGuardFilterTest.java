package com.pctheone.money_flow.security;

import com.pctheone.money_flow.services.ai.AiUsageService;
import com.pctheone.money_flow.services.ai.FixedWindowRateLimiter;
import com.pctheone.money_flow.utils.MutableClock;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

public class AbuseGuardFilterTest {

    AbuseGuardFilter filter;
    AiUsageService usage;
    MutableClock clock;

    @BeforeEach
    void setUp() {
        usage = Mockito.mock(AiUsageService.class);
        clock = new MutableClock(java.time.Instant.parse("2026-12-06T12:00:00Z"));
        filter = new AbuseGuardFilter();
        filter.aiUsageService = usage;
        filter.registerPerHour = 5;
        filter.aiPerMinute = 3;
        filter.limiter = new FixedWindowRateLimiter(clock);
    }

    MockHttpServletResponse send(String method, String path, String ip) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setRemoteAddr("10.0.0.2");
        request.addHeader("X-Forwarded-For", "6.6.6.6, " + ip);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    @Test
    void signUpsArePerIpPerHour() throws Exception {
        for (int i = 0; i < 5; i++)
            Assertions.assertEquals(200, send("POST", "/api/auth/register", "1.1.1.1").getStatus(), "sign-up " + i);
        MockHttpServletResponse sixth = send("POST", "/api/auth/register", "1.1.1.1");
        Assertions.assertEquals(429, sixth.getStatus());
        Assertions.assertEquals("{\"status\":\"RATE_LIMITED\"}", sixth.getContentAsString());
        //---- Another address is not affected; the forged first X-Forwarded-For hop is ignored.
        Assertions.assertEquals(200, send("POST", "/api/auth/register", "2.2.2.2").getStatus());

        clock.advance(java.time.Duration.ofMinutes(61));
        Assertions.assertEquals(200, send("POST", "/api/auth/register", "1.1.1.1").getStatus());
    }

    @Test
    void aiRequestsArePerIpPerMinuteAndOtherRoutesAreUntouched() throws Exception {
        for (int i = 0; i < 3; i++)
            Assertions.assertEquals(200, send("POST", "/api/agent/text", "1.1.1.1").getStatus());
        Assertions.assertEquals(429, send("POST", "/api/capture/voice", "1.1.1.1").getStatus());
        Assertions.assertEquals(200, send("GET", "/api/transactions", "1.1.1.1").getStatus());
        Assertions.assertEquals(200, send("POST", "/api/accounts", "1.1.1.1").getStatus());
    }

    @Test
    void aiRoutesAnswerPausedWithoutReachingTheController() throws Exception {
        Mockito.when(usage.paused()).thenReturn(true);
        MockHttpServletResponse response = send("POST", "/api/imports", "1.1.1.1");
        Assertions.assertEquals(503, response.getStatus());
        Assertions.assertEquals("{\"status\":\"AI_PAUSED\"}", response.getContentAsString());
        Assertions.assertEquals(200, send("GET", "/api/imports/3", "1.1.1.1").getStatus());
    }
}
