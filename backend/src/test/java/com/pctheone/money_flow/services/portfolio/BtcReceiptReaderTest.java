package com.pctheone.money_flow.services.portfolio;

import com.pctheone.money_flow.dto.BtcReceiptDTO;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.MovementKindEnum;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

//---- Parsing of the vision model's answer. The first answer is what the receipt of 2026-12-06 should produce.
class BtcReceiptReaderTest {

    @Test
    void fullReceipt() {
        BtcReceiptDTO r = BtcReceiptReader.parse("""
                {"is_receipt": true, "kind": "BUY", "currency": "BRL", "executed_at": "2026-11-23T15:48",
                 "total": "20000.00", "applied": "19880.00", "fee": "120.00", "btc_quantity": "0.05397513", "price": "368317.77"}
                """).orElseThrow();
        Assertions.assertEquals(MovementKindEnum.CONTRIBUTION, r.kind());
        Assertions.assertEquals(CurrencyEnum.BRL, r.currency());
        Assertions.assertEquals(LocalDateTime.of(2026, 11, 23, 15, 48), r.executedAt());
        Assertions.assertEquals(new BigDecimal("20000.00"), r.total());
        Assertions.assertEquals(new BigDecimal("19880.00"), r.applied());
        Assertions.assertEquals(new BigDecimal("120.00"), r.fee());
        Assertions.assertEquals(new BigDecimal("0.05397513"), r.btcQuantity());
        Assertions.assertEquals(new BigDecimal("368317.77"), r.price());
    }

    @Test
    void missingAndOddValuesBecomeNull() {
        BtcReceiptDTO r = BtcReceiptReader.parse("""
                ```json
                {"is_receipt": true, "kind": "SELL", "currency": "EUR", "executed_at": "ontem",
                 "total": 512.5, "applied": null, "fee": "-3", "btc_quantity": "0,01", "price": "abc"}
                ```""").orElseThrow();
        Assertions.assertEquals(MovementKindEnum.WITHDRAWAL, r.kind());
        Assertions.assertEquals(CurrencyEnum.EUR, r.currency());
        Assertions.assertNull(r.executedAt());
        Assertions.assertEquals(new BigDecimal("512.5"), r.total());
        Assertions.assertNull(r.applied());
        Assertions.assertNull(r.fee());
        Assertions.assertEquals(new BigDecimal("0.01"), r.btcQuantity());
        Assertions.assertNull(r.price());
    }

    @Test
    void notAReceiptOrNotJson() {
        Assertions.assertTrue(BtcReceiptReader.parse("{\"is_receipt\": false}").isEmpty());
        Assertions.assertTrue(BtcReceiptReader.parse("I cannot read this image").isEmpty());
    }
}
