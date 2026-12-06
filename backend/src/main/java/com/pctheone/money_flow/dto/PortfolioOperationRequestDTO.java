package com.pctheone.money_flow.dto;

import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.MovementKindEnum;
import com.pctheone.money_flow.enums.OperationSourceEnum;

import java.math.BigDecimal;
import java.time.Instant;

//---- A Bitcoin buy (CONTRIBUTION) or sale (WITHDRAWAL), typed or confirmed from a receipt.
//---- total: money that moved, fee included ("Total da transação"); fee defaults to 0; price is optional
//---- (1 BTC in `currency`). currency is BRL or EUR and picks the position. executedAt defaults to now.
public record PortfolioOperationRequestDTO(MovementKindEnum kind, CurrencyEnum currency, Instant executedAt,
                                           BigDecimal total, BigDecimal fee, BigDecimal btcQuantity,
                                           BigDecimal price, OperationSourceEnum source) {
}
