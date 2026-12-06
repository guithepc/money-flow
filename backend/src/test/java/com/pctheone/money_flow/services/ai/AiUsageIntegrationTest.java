package com.pctheone.money_flow.services.ai;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;

//---- The global daily budget against a real database (Flyway V18): spend adds up, the brake engages, the kill switch wins.
@SpringBootTest(properties = {
        "jwt.secret=tmpGFRC21ovxZhKhbd11YOC3Kw8YDyg5KcBb1dlMY0c=",
        "jwt.expiration=3600000",
        "ai.daily-budget-usd=1.00"
})
public class AiUsageIntegrationTest {

    @Autowired
    AiUsageService aiUsageService;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void clean() {
        jdbcTemplate.update("DELETE FROM ai_usage");
        aiUsageService.enabled = true;
    }

    void spend(String usd, AiFeature feature) {
        aiUsageService.record(new AiUsageService.Usage(null, feature, "gpt-4o-mini-2024-07-18", 1000, 100, new BigDecimal(usd), 120, true));
    }

    @Test
    void theBrakeEngagesWhenTodaysSpendReachesTheBudget() {
        spend("0.60", AiFeature.AGENT);
        Assertions.assertDoesNotThrow(() -> aiUsageService.ensureAvailable());
        Assertions.assertFalse(aiUsageService.paused());

        spend("0.40", AiFeature.STATEMENT);

        Assertions.assertThrows(AiPausedException.class, () -> aiUsageService.ensureAvailable());
        Assertions.assertTrue(aiUsageService.paused());
        AiUsageService.Summary summary = aiUsageService.summary();
        Assertions.assertEquals(0, new BigDecimal("1.00").compareTo(summary.spentUsd()));
        Assertions.assertEquals("AGENT", summary.byFeature().getFirst().feature());
        Assertions.assertTrue(summary.paused());
    }

    @Test
    void yesterdaysSpendDoesNotCount() {
        spend("5.00", AiFeature.AGENT);
        jdbcTemplate.update("UPDATE ai_usage SET created_at = now() - interval '2 days'");

        Assertions.assertDoesNotThrow(() -> aiUsageService.ensureAvailable());
    }

    @Test
    void theKillSwitchPausesAtOnce() {
        aiUsageService.enabled = false;
        Assertions.assertThrows(AiPausedException.class, () -> aiUsageService.ensureAvailable());
    }

    @Test
    void tokenCostUsesTheModelPrice() {
        //---- 1M input at 0.15 + 1M output at 0.60.
        Assertions.assertEquals(0, new BigDecimal("0.75").compareTo(aiUsageService.tokenCost("gpt-4o-mini", 1_000_000, 1_000_000)));
    }
}
