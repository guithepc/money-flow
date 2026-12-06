package com.pctheone.money_flow.dto;

import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.MovementKindEnum;

import java.math.BigDecimal;
import java.time.LocalDateTime;

//---- What was read from a receipt screenshot, for the owner to check before saving. Any field can be null
//---- when the receipt does not show it. executedAt is the time printed on the receipt, without a zone.
public record BtcReceiptDTO(MovementKindEnum kind, CurrencyEnum currency, LocalDateTime executedAt, BigDecimal total,
                            BigDecimal applied, BigDecimal fee, BigDecimal btcQuantity, BigDecimal price) {
}
