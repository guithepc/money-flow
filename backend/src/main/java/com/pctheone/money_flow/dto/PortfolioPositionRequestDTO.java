package com.pctheone.money_flow.dto;

import com.pctheone.money_flow.enums.AssetTypeEnum;
import com.pctheone.money_flow.enums.CurrencyEnum;

import java.math.BigDecimal;

//---- New position. currency: EUR or BRL for BTC (defaults to BRL), always BRL for CDI.
//---- cdiPercent (110 = 110% of CDI) and taxExempt (LCI/LCA) only apply to CDI.
public record PortfolioPositionRequestDTO(AssetTypeEnum assetType, String label, CurrencyEnum currency,
                                          BigDecimal cdiPercent, Boolean taxExempt) {
}
