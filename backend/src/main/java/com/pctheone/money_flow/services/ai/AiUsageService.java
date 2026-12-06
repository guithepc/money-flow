package com.pctheone.money_flow.services.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

//---- The AI budget (guardrails P0): every paid OpenAI call is recorded in ai_usage with an estimated cost, and
//---- once today's estimate (UTC day, as OpenAI bills) reaches ai.daily-budget-usd every AI route answers
//---- "paused" until midnight UTC. ai.enabled=false pauses it at once (kill switch, no deploy needed beyond the env var).
@Service
public class AiUsageService {

    private static final Logger log = LoggerFactory.getLogger(AiUsageService.class);

    //---- USD per 1M tokens {input, output}, matched by model prefix (OpenAI answers with snapshot names such as
    //---- gpt-4o-mini-2024-07-18). Estimates from the public price list: the budget is a brake, not the invoice.
    //---- Longest prefix wins, so gpt-4o-mini is not priced as gpt-4o.
    static final Map<String, double[]> PRICES = Map.of(
            "gpt-4o-mini", new double[]{0.15, 0.60},
            "gpt-4o", new double[]{2.50, 10.00},
            "gpt-4.1-mini", new double[]{0.40, 1.60},
            "gpt-4.1", new double[]{2.00, 8.00});
    //---- A model not in the list is priced like the most expensive one: an unknown model must not slip under the budget.
    static final double[] UNKNOWN_MODEL_PRICE = {2.50, 10.00};

    public record Usage(Integer ownerId, AiFeature feature, String model, long inputTokens, long outputTokens,
                        BigDecimal costUsd, long durationMs, boolean success) {}

    public record OwnerSpend(Integer ownerId, long calls, BigDecimal costUsd) {}

    public record FeatureSpend(String feature, long calls, long inputTokens, long outputTokens, BigDecimal costUsd) {}

    public record Summary(LocalDate day, boolean enabled, BigDecimal budgetUsd, BigDecimal spentUsd, boolean paused,
                          List<FeatureSpend> byFeature, List<OwnerSpend> topOwners) {}

    @Value("${ai.enabled:true}")
    boolean enabled;

    @Value("${ai.daily-budget-usd:5}")
    BigDecimal dailyBudgetUsd;

    //---- Transcriptions are billed per minute of audio; a voice note is under a minute, so a flat estimate per call.
    @Value("${ai.transcription-cost-usd:0.006}")
    BigDecimal transcriptionCostUsd;

    @Autowired
    JdbcTemplate jdbcTemplate;

    Clock clock = Clock.systemUTC();

    //---- Throws before anything is sent to OpenAI.
    public void ensureAvailable() {
        if (!enabled)
            throw new AiPausedException("AI is disabled (ai.enabled=false)");
        BigDecimal spent = spentToday();
        if (spent.compareTo(dailyBudgetUsd) >= 0) {
            log.warn("AI paused: today's estimated spend {} USD reached the daily budget of {} USD.", spent, dailyBudgetUsd);
            throw new AiPausedException("Daily AI budget reached");
        }
    }

    public boolean paused() {
        try {
            ensureAvailable();
            return false;
        } catch (AiPausedException e) {
            return true;
        }
    }

    public BigDecimal spentToday() {
        BigDecimal spent = jdbcTemplate.queryForObject("SELECT COALESCE(SUM(cost_usd), 0) FROM ai_usage WHERE created_at >= ?",
                BigDecimal.class, startOfToday());
        return spent == null ? BigDecimal.ZERO : spent;
    }

    //---- Recording must never break the user's request: a failure here is logged and swallowed.
    public void record(Usage usage) {
        try {
            jdbcTemplate.update("""
                    INSERT INTO ai_usage (owner_id, feature, model, input_tokens, output_tokens, cost_usd, duration_ms, success)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    """, usage.ownerId(), usage.feature().name(), truncate(usage.model(), 80), (int) Math.min(usage.inputTokens(), Integer.MAX_VALUE),
                    (int) Math.min(usage.outputTokens(), Integer.MAX_VALUE), usage.costUsd(), (int) Math.min(usage.durationMs(), Integer.MAX_VALUE),
                    usage.success());
        } catch (RuntimeException e) {
            log.error("Could not record AI usage for owner {} ({}): {}", usage.ownerId(), usage.feature(), e.getClass().getSimpleName());
        }
    }

    public BigDecimal tokenCost(String model, long inputTokens, long outputTokens) {
        double[] price = priceOf(model);
        BigDecimal cost = BigDecimal.valueOf(inputTokens).multiply(BigDecimal.valueOf(price[0]))
                .add(BigDecimal.valueOf(outputTokens).multiply(BigDecimal.valueOf(price[1])))
                .divide(BigDecimal.valueOf(1_000_000), 6, RoundingMode.HALF_UP);
        return cost;
    }

    public BigDecimal transcriptionCost() {
        return transcriptionCostUsd;
    }

    public Summary summary() {
        Timestamp since = startOfToday();
        List<FeatureSpend> byFeature = jdbcTemplate.query("""
                SELECT feature, COUNT(*) AS calls, SUM(input_tokens) AS input_tokens, SUM(output_tokens) AS output_tokens, SUM(cost_usd) AS cost
                FROM ai_usage WHERE created_at >= ? GROUP BY feature ORDER BY cost DESC
                """, (rs, i) -> new FeatureSpend(rs.getString("feature"), rs.getLong("calls"), rs.getLong("input_tokens"),
                rs.getLong("output_tokens"), rs.getBigDecimal("cost")), since);
        List<OwnerSpend> topOwners = jdbcTemplate.query("""
                SELECT owner_id, COUNT(*) AS calls, SUM(cost_usd) AS cost
                FROM ai_usage WHERE created_at >= ? GROUP BY owner_id ORDER BY cost DESC LIMIT 10
                """, (rs, i) -> new OwnerSpend((Integer) rs.getObject("owner_id"), rs.getLong("calls"), rs.getBigDecimal("cost")), since);
        BigDecimal spent = spentToday();
        return new Summary(LocalDate.now(clock), enabled, dailyBudgetUsd, spent, !enabled || spent.compareTo(dailyBudgetUsd) >= 0,
                byFeature, topOwners);
    }

    static double[] priceOf(String model) {
        if (model == null)
            return UNKNOWN_MODEL_PRICE;
        return PRICES.entrySet().stream()
                .filter(entry -> model.startsWith(entry.getKey()))
                .max(Comparator.comparingInt(entry -> entry.getKey().length()))
                .map(Map.Entry::getValue)
                .orElse(UNKNOWN_MODEL_PRICE);
    }

    private Timestamp startOfToday() {
        return Timestamp.from(LocalDate.now(clock).atStartOfDay().toInstant(ZoneOffset.UTC));
    }

    private static String truncate(String value, int max) {
        String text = value == null ? "unknown" : value;
        return text.length() > max ? text.substring(0, max) : text;
    }
}
