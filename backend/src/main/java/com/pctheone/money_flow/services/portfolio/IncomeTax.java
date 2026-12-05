package com.pctheone.money_flow.services.portfolio;

import java.math.BigDecimal;

//---- Brazilian regressive income tax on fixed income (CDB, Tesouro), by calendar days invested.
//---- IOF on withdrawals in the first 30 days is left out of the estimate.
public final class IncomeTax {

    private IncomeTax() {
    }

    public static BigDecimal regressiveRate(long days) {
        if (days <= 180) {
            return new BigDecimal("0.225");
        }
        if (days <= 360) {
            return new BigDecimal("0.20");
        }
        if (days <= 720) {
            return new BigDecimal("0.175");
        }
        return new BigDecimal("0.15");
    }
}
