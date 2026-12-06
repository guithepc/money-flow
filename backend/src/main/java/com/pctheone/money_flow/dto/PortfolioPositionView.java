package com.pctheone.money_flow.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

//---- One investment position as the owner sees it (BTC, CDI...). Contract between the portfolio (PCT-117) and the
//---- voice agent (PCT-116): keep both sides in step when changing it.
//---- quantity is null for positions without units (CDI). currentValueEur is null when there is no exchange rate.
//---- pricedAt is when the quote or CDI rate used was taken: it can be old if the price API was down.
public record PortfolioPositionView(
        String asset,
        String label,
        BigDecimal quantity,
        BigDecimal investedBrl,
        BigDecimal currentValueBrl,
        BigDecimal currentValueEur,
        BigDecimal profitBrl,
        BigDecimal profitPercent,
        LocalDateTime pricedAt) {
}
