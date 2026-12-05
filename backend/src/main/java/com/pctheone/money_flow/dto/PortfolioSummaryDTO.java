package com.pctheone.money_flow.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

//---- Whole portfolio. Totals add the positions that could be converted; eurBrl is the PTAX rate used.
public record PortfolioSummaryDTO(List<PortfolioPositionDTO> positions, BigDecimal totalBrl, BigDecimal totalEur,
                                  BigDecimal eurBrl, Instant eurBrlAt) {
}
