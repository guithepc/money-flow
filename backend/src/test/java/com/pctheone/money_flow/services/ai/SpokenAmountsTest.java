package com.pctheone.money_flow.services.ai;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

public class SpokenAmountsTest {

    static boolean said(String amount, String... texts) {
        return SpokenAmounts.said(new BigDecimal(amount), List.of(texts));
    }

    @Test
    void digitsInBrazilianAndDotNotation() {
        Assertions.assertTrue(said("40", "gastei 40 no mercado"));
        Assertions.assertTrue(said("40.50", "gastei 40,50 no mercado"));
        Assertions.assertTrue(said("25.90", "paid 25.90 for lunch"));
        Assertions.assertTrue(said("1500", "aluguel de 1.500 reais"));
        Assertions.assertTrue(said("1234.56", "R$ 1.234,56 no cartão"));
    }

    @Test
    void multipliersAfterDigits() {
        Assertions.assertTrue(said("2000", "recebi 2 mil de freela"));
        Assertions.assertTrue(said("1500", "1,5 mil no conserto"));
        Assertions.assertTrue(said("3000", "3k on rent"));
    }

    @Test
    void numberWordsInPortugueseAndEnglish() {
        Assertions.assertTrue(said("45", "quarenta e cinco reais de farmácia"));
        Assertions.assertTrue(said("125", "cento e vinte e cinco no mercado"));
        Assertions.assertTrue(said("2500", "dois mil e quinhentos de salário"));
        Assertions.assertTrue(said("250", "two hundred fifty on groceries"));
        Assertions.assertTrue(said("1000", "mil reais de aluguel"));
    }

    @Test
    void reaisAndCentavosSpokenApart() {
        Assertions.assertTrue(said("45.90", "45 reais e 90 centavos"));
        Assertions.assertTrue(said("25.90", "vinte e cinco e noventa no almoço"));
    }

    @Test
    void anAmountNobodySaidIsNotGrounded() {
        Assertions.assertFalse(said("400", "gastei 40 no mercado"));
        Assertions.assertFalse(said("5000", "paguei a conta de luz"));
        Assertions.assertFalse(said("90", "gastei quarenta e cinco"));
        Assertions.assertFalse(said("40", ""));
    }

    @Test
    void thePreviousMessageCountsForAConfirmation() {
        Assertions.assertTrue(said("60000", "sim", "gastei 60 mil no carro"));
    }
}
