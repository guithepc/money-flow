package com.pctheone.money_flow.services.portfolio;

import com.pctheone.money_flow.enums.MovementKindEnum;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

//---- Known case: the 23 business days of October 2025, all with CDI at 0.055131% a day (SGS series 12).
//---- R$ 1,000 at 100% of CDI from 01/10 to 01/11 = 1000 x 1.00055131^23 = R$ 1,012.76, the monthly CDI of 1.28%.
class CdiCalculatorTest {

    static final LocalDate OCT_1 = LocalDate.of(2025, 10, 1);
    static final LocalDate NOV_1 = LocalDate.of(2025, 11, 1);
    static final Map<LocalDate, BigDecimal> OCTOBER_2025 = october2025();

    static Map<LocalDate, BigDecimal> october2025() {
        Map<LocalDate, BigDecimal> rates = new TreeMap<>();
        for (int day : new int[]{1, 2, 3, 6, 7, 8, 9, 10, 13, 14, 15, 16, 17, 20, 21, 22, 23, 24, 27, 28, 29, 30, 31}) {
            rates.put(LocalDate.of(2025, 10, day), new BigDecimal("0.055131"));
        }
        return rates;
    }

    static CdiCalculator.Flow in(LocalDate date, String amount) {
        return new CdiCalculator.Flow(MovementKindEnum.CONTRIBUTION, date, new BigDecimal(amount));
    }

    static CdiCalculator.Flow out(LocalDate date, String amount) {
        return new CdiCalculator.Flow(MovementKindEnum.WITHDRAWAL, date, new BigDecimal(amount));
    }

    @Test
    void oneMonthAtHundredPercent() {
        CdiCalculator.Result r = CdiCalculator.value(List.of(in(OCT_1, "1000")), new BigDecimal("100"), true, OCTOBER_2025, NOV_1);
        Assertions.assertEquals(new BigDecimal("1012.76"), r.gross());
        Assertions.assertEquals(new BigDecimal("1000.00"), r.principal());
        Assertions.assertEquals(new BigDecimal("0.00"), r.incomeTax());
        Assertions.assertEquals(LocalDate.of(2025, 10, 31), r.lastRateDate());
    }

    @Test
    void cdbAtHundredTenPercentPaysTwentyTwoAndAHalfPercentTaxInTheFirstSixMonths() {
        CdiCalculator.Result r = CdiCalculator.value(List.of(in(OCT_1, "1000")), new BigDecimal("110"), false, OCTOBER_2025, NOV_1);
        //---- 1000 x (1 + 0.00055131 x 1.1)^23 = 1014.0416; tax = 22.5% of the income.
        Assertions.assertEquals(new BigDecimal("1014.04"), r.gross());
        Assertions.assertEquals(new BigDecimal("3.16"), r.incomeTax());
        Assertions.assertEquals(new BigDecimal("1010.88"), r.net());
    }

    @Test
    void sameDayValueIsThePrincipal() {
        CdiCalculator.Result r = CdiCalculator.value(List.of(in(OCT_1, "1000")), new BigDecimal("100"), false, OCTOBER_2025, OCT_1);
        Assertions.assertEquals(new BigDecimal("1000.00"), r.gross());
        Assertions.assertEquals(new BigDecimal("0.00"), r.incomeTax());
    }

    @Test
    void contributionAfterTheValuationDateIsIgnored() {
        CdiCalculator.Result r = CdiCalculator.value(List.of(in(OCT_1, "1000"), in(NOV_1.plusDays(3), "500")),
                new BigDecimal("100"), true, OCTOBER_2025, NOV_1);
        Assertions.assertEquals(new BigDecimal("1012.76"), r.gross());
    }

    @Test
    void withdrawalTakesFromTheOldestContributionFirst() {
        List<CdiCalculator.Flow> flows = List.of(
                in(OCT_1, "1000"),
                in(LocalDate.of(2025, 10, 15), "500"),
                out(LocalDate.of(2025, 10, 20), "600"));
        CdiCalculator.Result r = CdiCalculator.value(flows, new BigDecimal("100"), false, OCTOBER_2025, NOV_1);
        //---- Worked out by hand: 1000 x I(23) + 500 x I(23)/I(10) - 600 x I(23)/I(13), with I(n) = 1.00055131^n.
        Assertions.assertEquals(new BigDecimal("913.04"), r.gross());
        Assertions.assertEquals(new BigDecimal("904.28"), r.principal());
        Assertions.assertEquals(new BigDecimal("1.97"), r.incomeTax());
    }

    @Test
    void withdrawingEverythingEmptiesThePosition() {
        List<CdiCalculator.Flow> flows = List.of(in(OCT_1, "1000"), out(LocalDate.of(2025, 10, 20), "5000"));
        CdiCalculator.Result r = CdiCalculator.value(flows, new BigDecimal("100"), false, OCTOBER_2025, NOV_1);
        Assertions.assertEquals(new BigDecimal("0.00"), r.gross());
        Assertions.assertEquals(new BigDecimal("0.00"), r.principal());
        Assertions.assertTrue(r.overdrawn().compareTo(new BigDecimal("3990")) > 0);
    }

    @Test
    void withoutRatesTheValueStaysAtThePrincipal() {
        CdiCalculator.Result r = CdiCalculator.value(List.of(in(OCT_1, "1000")), new BigDecimal("100"), false, Map.of(), NOV_1);
        Assertions.assertEquals(new BigDecimal("1000.00"), r.gross());
        Assertions.assertNull(r.lastRateDate());
    }
}
