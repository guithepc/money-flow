package com.pctheone.money_flow.services.portfolio;

import com.pctheone.money_flow.enums.MovementKindEnum;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

class BtcCalculatorTest {

    static BtcCalculator.Flow buy(String day, String amount, String qty) {
        return new BtcCalculator.Flow(MovementKindEnum.CONTRIBUTION, Instant.parse(day + "T12:00:00Z"), new BigDecimal(amount), new BigDecimal(qty));
    }

    static BtcCalculator.Flow sell(String day, String amount, String qty) {
        return new BtcCalculator.Flow(MovementKindEnum.WITHDRAWAL, Instant.parse(day + "T12:00:00Z"), new BigDecimal(amount), new BigDecimal(qty));
    }

    @Test
    void buysAddUp() {
        BtcCalculator.Result r = BtcCalculator.holding(List.of(
                buy("2025-01-10", "1000", "0.01"),
                buy("2025-03-10", "3000", "0.02")));
        Assertions.assertEquals(new BigDecimal("0.03000000"), r.quantity());
        Assertions.assertEquals(new BigDecimal("4000.00"), r.cost());
    }

    @Test
    void aSaleRemovesCoinsAtTheAverageCost() {
        //---- Average cost 4000 / 0.03; selling 0.01 takes a third of the cost whatever the sale price.
        BtcCalculator.Result r = BtcCalculator.holding(List.of(
                buy("2025-01-10", "1000", "0.01"),
                buy("2025-03-10", "3000", "0.02"),
                sell("2025-06-01", "2500", "0.01")));
        Assertions.assertEquals(new BigDecimal("0.02000000"), r.quantity());
        Assertions.assertEquals(new BigDecimal("2666.67"), r.cost());
    }

    @Test
    void sellingEverythingLeavesNothing() {
        BtcCalculator.Result r = BtcCalculator.holding(List.of(
                buy("2025-01-10", "1000", "0.01"),
                sell("2025-06-01", "2500", "0.01")));
        Assertions.assertEquals(0, r.quantity().signum());
        Assertions.assertEquals(0, r.cost().signum());
    }

    @Test
    void oversellIsFoundInDateOrder() {
        Assertions.assertTrue(BtcCalculator.firstOversell(List.of(
                buy("2025-01-10", "1000", "0.01"),
                sell("2025-01-10", "900", "0.01"))).isEmpty());
        Assertions.assertEquals(Instant.parse("2025-01-01T12:00:00Z"), BtcCalculator.firstOversell(List.of(
                buy("2025-01-10", "1000", "0.01"),
                sell("2025-01-01", "900", "0.005"))).orElseThrow().at());
    }
}
