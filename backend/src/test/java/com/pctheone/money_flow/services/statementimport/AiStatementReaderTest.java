package com.pctheone.money_flow.services.statementimport;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

public class AiStatementReaderTest {

    @Test
    void recognisesPdfAndImagesByTheirBytes() {
        Assertions.assertEquals(AiStatementReader.Kind.PDF, AiStatementReader.kindOf("%PDF-1.7 xxxxxxxx".getBytes(StandardCharsets.US_ASCII)).orElseThrow());
        Assertions.assertEquals(AiStatementReader.Kind.IMAGE, AiStatementReader.kindOf(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0, 0, 0, 0, 0, 0, 0, 0}).orElseThrow());
        Assertions.assertEquals(AiStatementReader.Kind.IMAGE, AiStatementReader.kindOf(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0, 0, 0, 0, 0, 0, 0, 0}).orElseThrow());
        Assertions.assertTrue(AiStatementReader.kindOf("Data,Valor,Identificador".getBytes(StandardCharsets.UTF_8)).isEmpty());
    }

    @Test
    void totalsThatAddUpReconcile() {
        String json = """
                ```json
                {"currency": "eur", "openingBalance": "1000.00", "closingBalance": 873.40,
                 "lines": [{"date": "2024-03-01", "description": "PINGO DOCE", "amount": "-23.45", "balance": null},
                           {"date": "2024-03-02", "description": "RENDA", "amount": "-103.15", "balance": null}]}
                ```""";
        ParsedStatement statement = AiStatementReader.parse(json, AiStatementReader.Kind.PDF);

        Assertions.assertEquals(StatementFormat.PDF, statement.format());
        Assertions.assertEquals(ParsedStatement.Reconciliation.OK, statement.reconciliation());
        Assertions.assertEquals("EUR", statement.lines().getFirst().currency());
        Assertions.assertEquals(LocalDate.of(2024, 3, 2), statement.lines().get(1).date());
        Assertions.assertEquals(0, new BigDecimal("873.40").compareTo(statement.closingBalance()));
    }

    //---- A line the model skipped or misread breaks the totals: the user is warned instead of importing wrong data.
    @Test
    void totalsThatDontAddUpAreAMismatch() {
        String json = """
                {"openingBalance": "1000.00", "closingBalance": "800.00",
                 "lines": [{"date": "2024-03-01", "description": "PINGO DOCE", "amount": "-23.45"}]}""";
        Assertions.assertEquals(ParsedStatement.Reconciliation.MISMATCH, AiStatementReader.parse(json, AiStatementReader.Kind.IMAGE).reconciliation());
    }

    @Test
    void runningBalanceWorksNewestFirstToo() {
        String json = """
                {"lines": [{"date": "2024-03-02", "description": "B", "amount": "-10.00", "balance": "80.00"},
                           {"date": "2024-03-01", "description": "A", "amount": "-10.00", "balance": "90.00"}]}""";
        Assertions.assertEquals(ParsedStatement.Reconciliation.OK, AiStatementReader.parse(json, AiStatementReader.Kind.IMAGE).reconciliation());
        String noBalances = """
                {"lines": [{"date": "2024-03-02", "description": "B", "amount": "-10.00"}]}""";
        Assertions.assertEquals(ParsedStatement.Reconciliation.UNAVAILABLE, AiStatementReader.parse(noBalances, AiStatementReader.Kind.IMAGE).reconciliation());
    }

    @Test
    void notAStatementIsRefused() {
        Assertions.assertEquals(StatementParseException.Code.NOT_A_STATEMENT, Assertions.assertThrows(StatementParseException.class,
                () -> AiStatementReader.parse("{\"error\": \"NOT_A_STATEMENT\"}", AiStatementReader.Kind.IMAGE)).code());
        Assertions.assertThrows(StatementParseException.class, () -> AiStatementReader.parse("not json", AiStatementReader.Kind.PDF));
        Assertions.assertThrows(StatementParseException.class, () -> AiStatementReader.parse(
                "{\"lines\": [{\"date\": \"ontem\", \"amount\": \"-1\"}]}", AiStatementReader.Kind.PDF));
    }
}
