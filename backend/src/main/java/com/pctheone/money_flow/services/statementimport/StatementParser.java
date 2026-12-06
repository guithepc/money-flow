package com.pctheone.money_flow.services.statementimport;

//---- Deterministic entry point: OFX and bank CSVs. PDF and photos go to AiStatementReader instead.
public final class StatementParser {

    static final int MAX_LINES = 2000;

    private StatementParser() {}

    public static ParsedStatement parse(byte[] bytes) {
        if (bytes == null || bytes.length == 0)
            throw new StatementParseException(StatementParseException.Code.EMPTY, "The file is empty");
        String text = StatementText.decode(bytes);
        ParsedStatement statement = OfxParser.looksLike(text)
                ? OfxParser.parse(text)
                : CsvStatementParser.parse(text).orElseThrow(() -> new StatementParseException(StatementParseException.Code.UNSUPPORTED, "Unrecognised file: supported are PDF, photos, OFX and the CSV exports of Revolut and Nubank"));
        if (statement.lines().size() > MAX_LINES)
            throw new StatementParseException(StatementParseException.Code.TOO_MANY_LINES, "The statement has more than " + MAX_LINES + " lines: export a shorter period");
        return statement;
    }
}
