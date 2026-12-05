package com.pctheone.money_flow.dto;

import com.pctheone.money_flow.enums.MovementKindEnum;

import java.math.BigDecimal;
import java.time.LocalDate;

public record PortfolioMovementDTO(Integer movementId, Integer positionId, MovementKindEnum kind, LocalDate date,
                                   BigDecimal amount, BigDecimal btcQuantity) {
}
