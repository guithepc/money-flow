package com.pctheone.money_flow.services.portfolio;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

class IncomeTaxTest {

    @Test
    void regressiveTable() {
        Assertions.assertEquals(new BigDecimal("0.225"), IncomeTax.regressiveRate(0));
        Assertions.assertEquals(new BigDecimal("0.225"), IncomeTax.regressiveRate(180));
        Assertions.assertEquals(new BigDecimal("0.20"), IncomeTax.regressiveRate(181));
        Assertions.assertEquals(new BigDecimal("0.20"), IncomeTax.regressiveRate(360));
        Assertions.assertEquals(new BigDecimal("0.175"), IncomeTax.regressiveRate(361));
        Assertions.assertEquals(new BigDecimal("0.175"), IncomeTax.regressiveRate(720));
        Assertions.assertEquals(new BigDecimal("0.15"), IncomeTax.regressiveRate(721));
    }
}
