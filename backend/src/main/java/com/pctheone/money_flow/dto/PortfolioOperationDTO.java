package com.pctheone.money_flow.dto;

import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.MovementKindEnum;
import com.pctheone.money_flow.enums.OperationSourceEnum;

import java.math.BigDecimal;
import java.time.Instant;

//---- applied: what went into (buy) or came out of (sale) Bitcoin itself, total minus fee on a buy, total plus fee on a sale.
public record PortfolioOperationDTO(Integer operationId, MovementKindEnum kind, CurrencyEnum currency, Instant executedAt,
                                    BigDecimal total, BigDecimal fee, BigDecimal applied, BigDecimal btcQuantity,
                                    BigDecimal price, OperationSourceEnum source) {
}
