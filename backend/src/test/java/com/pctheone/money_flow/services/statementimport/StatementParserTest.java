package com.pctheone.money_flow.services.statementimport;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

public class StatementParserTest {

    //---- Itaú-style OFX 1.x: SGML without closing leaf tags, Windows-1252, description in MEMO, a zero "SALDO" line.
    @Test
    void readsSgmlOfxInWindows1252() {
        String ofx = """
                OFXHEADER:100
                DATA:OFXSGML
                CHARSET:1252

                <OFX><BANKMSGSRSV1><STMTTRNRS><STMTRS><CURDEF>BRL
                <BANKTRANLIST><DTSTART>20241101<DTEND>20241130
                <STMTTRN><TRNTYPE>DEBIT<DTPOSTED>20241103120000[-3:BRT]<TRNAMT>-1.234,56<FITID>1<MEMO>PAG BOLETO ALUGUEL
                </STMTTRN>
                <STMTTRN><TRNTYPE>CREDIT<DTPOSTED>20241105<TRNAMT>5000.00<FITID>2<MEMO>SALÁRIO ACME
                </STMTTRN>
                <STMTTRN><TRNTYPE>OTHER<DTPOSTED>20241105<TRNAMT>0.00<FITID>3<MEMO>SALDO DO DIA
                </STMTTRN>
                </BANKTRANLIST><LEDGERBAL><BALAMT>4765.44<DTASOF>20241130</LEDGERBAL>
                </STMTRS></STMTTRNRS></BANKMSGSRSV1></OFX>
                """;
        ParsedStatement statement = StatementParser.parse(ofx.getBytes(Charset.forName("windows-1252")));

        Assertions.assertEquals(StatementFormat.OFX, statement.format());
        Assertions.assertEquals(2, statement.lines().size());
        Assertions.assertEquals(new BigDecimal("-1234.56"), statement.lines().get(0).amount());
        Assertions.assertEquals(LocalDate.of(2024, 11, 3), statement.lines().get(0).date());
        Assertions.assertEquals("SALÁRIO ACME", statement.lines().get(1).description());
        Assertions.assertEquals("BRL", statement.lines().get(1).currency());
        Assertions.assertEquals(new BigDecimal("4765.44"), statement.closingBalance());
        Assertions.assertEquals(new BigDecimal("1000.00"), statement.openingBalance());
        Assertions.assertEquals(ParsedStatement.Reconciliation.UNAVAILABLE, statement.reconciliation());
    }

    @Test
    void readsXmlOfxJoiningNameAndMemo() {
        String ofx = """
                <?xml version="1.0" encoding="UTF-8"?><?OFX OFXHEADER="200" VERSION="220"?>
                <OFX><CREDITCARDMSGSRSV1><CCSTMTTRNRS><CCSTMTRS><CURDEF>EUR</CURDEF><BANKTRANLIST>
                <STMTTRN><TRNTYPE>DEBIT</TRNTYPE><DTPOSTED>20240302</DTPOSTED><TRNAMT>-23.45</TRNAMT><NAME>PINGO DOCE</NAME><MEMO>LISBOA &amp; CO</MEMO></STMTTRN>
                </BANKTRANLIST></CCSTMTRS></CCSTMTTRNRS></CREDITCARDMSGSRSV1></OFX>
                """;
        ParsedStatement statement = StatementParser.parse(ofx.getBytes(StandardCharsets.UTF_8));

        Assertions.assertEquals("PINGO DOCE LISBOA & CO", statement.lines().getFirst().description());
        Assertions.assertEquals("EUR", statement.lines().getFirst().currency());
        Assertions.assertNull(statement.closingBalance());
    }

    @Test
    void readsRevolutCsvAndChecksTheRunningBalance() {
        String csv = """
                Type,Product,Started Date,Completed Date,Description,Amount,Fee,Currency,State,Balance
                CARD_PAYMENT,Current,2024-03-02 10:00:00,2024-03-03 09:00:00,Pingo Doce,-23.45,0.00,EUR,COMPLETED,976.55
                TOPUP,Current,2024-03-01 08:00:00,2024-03-01 08:00:01,Top-Up by *1234,1000.00,0.00,EUR,COMPLETED,1000.00
                CARD_PAYMENT,Current,2024-03-04 12:00:00,,Uber,-8.10,0.00,EUR,PENDING,
                ATM,Current,2024-03-05 12:00:00,2024-03-05 12:00:00,Cash at ATM,-50.00,1.50,EUR,COMPLETED,925.05
                """;
        ParsedStatement statement = StatementParser.parse(csv.getBytes(StandardCharsets.UTF_8));

        Assertions.assertEquals(StatementFormat.REVOLUT_CSV, statement.format());
        Assertions.assertEquals(3, statement.lines().size());
        Assertions.assertEquals(1, statement.skippedNotCompleted());
        //---- Sorted by time: the top-up comes first even though the file listed it second.
        Assertions.assertEquals("TOPUP", statement.lines().getFirst().bankType());
        Assertions.assertEquals(new BigDecimal("-51.50"), statement.lines().get(2).amount());
        Assertions.assertEquals(ParsedStatement.Reconciliation.OK, statement.reconciliation());
        Assertions.assertEquals(new BigDecimal("0.00"), statement.openingBalance());
        Assertions.assertEquals(new BigDecimal("925.05"), statement.closingBalance());
    }

    @Test
    void revolutBalanceThatDoesNotAddUpIsAMismatch() {
        String csv = """
                Type,Product,Started Date,Completed Date,Description,Amount,Fee,Currency,State,Balance
                CARD_PAYMENT,Current,2024-03-02 10:00:00,2024-03-02 10:00:00,Pingo Doce,-23.45,0.00,EUR,COMPLETED,976.55
                CARD_PAYMENT,Current,2024-03-03 10:00:00,2024-03-03 10:00:00,Continente,-10.00,0.00,EUR,COMPLETED,900.00
                """;
        Assertions.assertEquals(ParsedStatement.Reconciliation.MISMATCH, StatementParser.parse(csv.getBytes(StandardCharsets.UTF_8)).reconciliation());
    }

    @Test
    void readsPortugueseRevolutHeaders() {
        String csv = """
                Tipo,Produto,Data de início,Data de Conclusão,Descrição,Montante,Comissão,Moeda,Estado,Saldo
                CARD_PAYMENT,Atual,2024-03-02 10:00:00,2024-03-02 10:00:00,Pingo Doce,-23.45,0.00,EUR,CONCLUÍDA,976.55
                """;
        ParsedStatement statement = StatementParser.parse(csv.getBytes(StandardCharsets.UTF_8));
        Assertions.assertEquals(StatementFormat.REVOLUT_CSV, statement.format());
        Assertions.assertEquals("Pingo Doce", statement.lines().getFirst().description());
    }

    @Test
    void readsNubankAccountAndCardCsv() {
        String account = "﻿Data,Valor,Identificador,Descrição\n05/11/2024,-45.90,abc,\"Compra no débito - Padaria, Pão\"\n06/11/2024,1500.00,def,Transferência recebida\n";
        ParsedStatement accountStatement = StatementParser.parse(account.getBytes(StandardCharsets.UTF_8));
        Assertions.assertEquals(StatementFormat.NUBANK_ACCOUNT_CSV, accountStatement.format());
        Assertions.assertEquals("Compra no débito - Padaria, Pão", accountStatement.lines().getFirst().description());
        Assertions.assertEquals(new BigDecimal("-45.90"), accountStatement.lines().getFirst().amount());
        Assertions.assertEquals(LocalDate.of(2024, 11, 5), accountStatement.lines().getFirst().date());

        String card = "date,title,amount\n2024-11-02,Ifood,32.50\n2024-11-10,Pagamento recebido,-500.00\n";
        ParsedStatement cardStatement = StatementParser.parse(card.getBytes(StandardCharsets.UTF_8));
        Assertions.assertEquals(StatementFormat.NUBANK_CARD_CSV, cardStatement.format());
        Assertions.assertEquals(new BigDecimal("-32.50"), cardStatement.lines().getFirst().amount());
        Assertions.assertEquals(new BigDecimal("500.00"), cardStatement.lines().get(1).amount());
    }

    @Test
    void unknownCsvIsRefusedWithACode() {
        StatementParseException e = Assertions.assertThrows(StatementParseException.class,
                () -> StatementParser.parse("foo;bar\n1;2\n".getBytes(StandardCharsets.UTF_8)));
        Assertions.assertEquals(StatementParseException.Code.UNSUPPORTED, e.code());
        Assertions.assertEquals(StatementParseException.Code.EMPTY,
                Assertions.assertThrows(StatementParseException.class, () -> StatementParser.parse(new byte[0])).code());
    }

    @Test
    void amountsInEveryNotation() {
        Assertions.assertEquals(new BigDecimal("-1234.56"), StatementText.amount("-1.234,56").orElseThrow());
        Assertions.assertEquals(new BigDecimal("1234.56"), StatementText.amount("1,234.56").orElseThrow());
        Assertions.assertEquals(new BigDecimal("-45.90"), StatementText.amount("-45.90").orElseThrow());
        Assertions.assertEquals(new BigDecimal("12.5"), StatementText.amount("12,5").orElseThrow());
        Assertions.assertEquals(new BigDecimal("10.00"), StatementText.amount("R$ 10,00").orElseThrow());
        Assertions.assertEquals(new BigDecimal("100000"), StatementText.amount("100.000").orElseThrow());
        Assertions.assertTrue(StatementText.amount("").isEmpty());
    }
}
