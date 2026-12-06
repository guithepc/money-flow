package com.pctheone.money_flow.dto;

import com.pctheone.money_flow.enums.CurrencyEnum;

import java.math.BigDecimal;
import java.time.Instant;

//---- The owner's Bitcoin in one currency, valued now. invested (cost of the coins still held, fees included),
//---- averagePrice, currentValue and profit are in `currency`; currentValueBrl/Eur convert it for the totals
//---- (null without an exchange rate). currentValue is null when there was never a quote.
//---- quote is 1 BTC now; pricedAt is when it was taken; stale says it is older than expected.
public record PortfolioPositionDTO(Integer positionId, String label, CurrencyEnum currency, BigDecimal quantity,
                                   BigDecimal invested, BigDecimal averagePrice, BigDecimal currentValue,
                                   BigDecimal profit, BigDecimal profitPercent,
                                   BigDecimal currentValueBrl, BigDecimal currentValueEur,
                                   BigDecimal quote, Instant pricedAt, boolean stale) {
}
