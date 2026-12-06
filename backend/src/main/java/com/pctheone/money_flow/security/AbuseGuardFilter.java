package com.pctheone.money_flow.security;

import com.pctheone.money_flow.services.ai.AiFeature;
import com.pctheone.money_flow.services.ai.AiUsageService;
import com.pctheone.money_flow.services.ai.FixedWindowRateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

//---- Guardrails P0, in front of everything (before authentication):
//----  - sign-ups per IP per hour, so nobody scripts thousands of accounts to multiply the per-account AI quotas;
//----  - paid AI requests per IP per minute, the same idea for a burst from one place;
//----  - while AI is paused (kill switch or daily budget), AI routes answer 503 AI_PAUSED before any quota is spent.
//---- Traefik also rate-limits the whole API (ratelimit@file); these limits are narrower and live with the app.
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class AbuseGuardFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(AbuseGuardFilter.class);

    @Value("${ai.rate-limit.register-per-hour:5}")
    int registerPerHour;

    @Value("${ai.rate-limit.ai-per-minute:30}")
    int aiPerMinute;

    @Autowired
    AiUsageService aiUsageService;

    FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(Clock.systemUTC());

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI();
        String method = request.getMethod();
        if ("POST".equalsIgnoreCase(method) && "/api/auth/register".equals(path)) {
            if (!limiter.allow("register:" + clientIp(request), registerPerHour, Duration.ofHours(1))) {
                log.warn("Sign-up rate limit reached for one IP.");
                reject(response, 429, "RATE_LIMITED");
                return;
            }
        }
        Optional<AiFeature> paid = AiFeature.paidRoute(method, path);
        if (paid.isPresent()) {
            if (!limiter.allow("ai:" + clientIp(request), aiPerMinute, Duration.ofMinutes(1))) {
                log.warn("AI rate limit reached for one IP ({}).", paid.get());
                reject(response, 429, "RATE_LIMITED");
                return;
            }
            if (aiUsageService.paused()) {
                reject(response, 503, "AI_PAUSED");
                return;
            }
        }
        chain.doFilter(request, response);
    }

    //---- Behind Traefik the backend is not published: the last X-Forwarded-For entry is the address Traefik saw.
    //---- Earlier entries come from the client and can be forged, so they are ignored.
    static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            String[] hops = forwarded.split(",");
            String last = hops[hops.length - 1].trim();
            if (!last.isEmpty())
                return last;
        }
        return request.getRemoteAddr();
    }

    private static void reject(HttpServletResponse response, int status, String code) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"status\":\"" + code + "\"}");
    }
}
