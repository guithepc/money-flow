package com.pctheone.money_flow.dto;

import com.pctheone.money_flow.enums.MovementKindEnum;

import java.math.BigDecimal;
import java.time.LocalDate;

//---- A contribution or withdrawal. amount is in the position's currency (fees included on a BTC buy);
//---- btcQuantity is required for BTC and ignored for CDI. date defaults to today.
public record PortfolioMovementRequestDTO(MovementKindEnum kind, LocalDate date, BigDecimal amount, BigDecimal btcQuantity) {
}
