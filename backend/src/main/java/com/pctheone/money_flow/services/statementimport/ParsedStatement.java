package com.pctheone.money_flow.services.statementimport;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

//---- What a parser read from the file, before anything touches the database.
//---- amount is signed (negative = money out). currency is null when the file doesn't say.
public record ParsedStatement(
        StatementFormat format,
        List<Line> lines,
        Reconciliation reconciliation,
        BigDecimal openingBalance,
        BigDecimal closingBalance,
        int skippedNotCompleted) {

    public record Line(LocalDate date, String description, BigDecimal amount, String currency, String bankType) {}

    //---- OK: the statement's own balances add up with its lines. MISMATCH: they don't (wrong parse or missing lines).
    //---- UNAVAILABLE: the format carries no running balance to check against.
    public enum Reconciliation { OK, MISMATCH, UNAVAILABLE }
}
