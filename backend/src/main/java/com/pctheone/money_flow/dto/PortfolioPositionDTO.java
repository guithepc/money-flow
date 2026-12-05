package com.pctheone.money_flow.dto;

import com.pctheone.money_flow.enums.AssetTypeEnum;
import com.pctheone.money_flow.enums.CurrencyEnum;

import java.math.BigDecimal;
import java.time.Instant;

//---- A position valued now. invested, currentValue, profit and netValue are in the position's currency;
//---- currentValueBrl/Eur convert it for the totals (null without an exchange rate). currentValue is null
//---- when there was never a quote. netValue subtracts the estimated income tax (CDB); equals currentValue otherwise.
//---- pricedAt is when the quote or the last CDI used was published; stale says it is older than expected.
public record PortfolioPositionDTO(Integer positionId, AssetTypeEnum assetType, String label, CurrencyEnum currency,
                                   BigDecimal cdiPercent, boolean taxExempt, BigDecimal quantity,
                                   BigDecimal invested, BigDecimal currentValue, BigDecimal profit,
                                   BigDecimal profitPercent, BigDecimal incomeTax, BigDecimal netValue,
                                   BigDecimal currentValueBrl, BigDecimal currentValueEur,
                                   Instant pricedAt, boolean stale) {
}
