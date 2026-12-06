package com.pctheone.money_flow.services.statementimport;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

//---- OFX 1.x (SGML, leaf tags never closed) and 2.x (XML). Itaú, Millennium, Nubank and most banks export it.
//---- Only what the import needs: each STMTTRN, the currency and the ledger balance.
final class OfxParser {

    private static final Pattern TRANSACTION = Pattern.compile("<STMTTRN>(.*?)</STMTTRN>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);
    private static final Pattern LEDGER = Pattern.compile("<LEDGERBAL>(.*?)(</LEDGERBAL>|<AVAILBAL>|</STMTRS>|</CCSTMTRS>)", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private OfxParser() {}

    static boolean looksLike(String text) {
        String head = text.substring(0, Math.min(text.length(), 4000)).toUpperCase(Locale.ROOT);
        return head.contains("OFXHEADER") || head.contains("<OFX>");
    }

    static ParsedStatement parse(String text) {
        String currency = field(text, "CURDEF").map(c -> c.toUpperCase(Locale.ROOT)).orElse(null);
        List<ParsedStatement.Line> lines = new ArrayList<>();
        Matcher matcher = TRANSACTION.matcher(text);
        while (matcher.find()) {
            String block = matcher.group(1);
            Optional<BigDecimal> amount = field(block, "TRNAMT").flatMap(StatementText::amount);
            Optional<LocalDate> date = field(block, "DTPOSTED").flatMap(OfxParser::date);
            if (amount.isEmpty() || date.isEmpty())
                throw new StatementParseException("OFX transaction without a readable date or amount");
            String description = description(field(block, "NAME").orElse(""), field(block, "MEMO").orElse(""));
            //---- Some banks list "SALDO ANTERIOR"/"SALDO DO DIA" as zero-amount lines: they aren't movements.
            if (amount.get().signum() == 0)
                continue;
            lines.add(new ParsedStatement.Line(date.get(), description, amount.get(), currency, field(block, "TRNTYPE").orElse(null)));
        }
        if (lines.isEmpty())
            throw new StatementParseException("OFX file has no transactions");

        BigDecimal closing = null;
        Matcher ledger = LEDGER.matcher(text);
        if (ledger.find())
            closing = field(ledger.group(1), "BALAMT").flatMap(StatementText::amount).orElse(null);
        BigDecimal opening = closing == null ? null : closing.subtract(lines.stream().map(ParsedStatement.Line::amount).reduce(BigDecimal.ZERO, BigDecimal::add));
        //---- OFX has no running balance per line, so there is nothing independent to check the sum against.
        return new ParsedStatement(StatementFormat.OFX, lines, ParsedStatement.Reconciliation.UNAVAILABLE, opening, closing, 0);
    }

    //---- Itaú puts the text in MEMO, Nubank in MEMO, others in NAME (truncated) with the rest in MEMO.
    private static String description(String name, String memo) {
        String n = name.trim();
        String m = memo.trim();
        if (n.isEmpty() || m.toUpperCase(Locale.ROOT).contains(n.toUpperCase(Locale.ROOT)))
            return m;
        if (m.isEmpty() || n.toUpperCase(Locale.ROOT).contains(m.toUpperCase(Locale.ROOT)))
            return n;
        return n + " " + m;
    }

    //---- "<TAG>value" up to the next tag or line break; works for SGML and XML.
    static Optional<String> field(String text, String tag) {
        Matcher matcher = Pattern.compile("<" + tag + ">([^<\\r\\n]*)", Pattern.CASE_INSENSITIVE).matcher(text);
        if (!matcher.find())
            return Optional.empty();
        String value = unescape(matcher.group(1).trim());
        return value.isEmpty() ? Optional.empty() : Optional.of(value);
    }

    private static String unescape(String value) {
        return value.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'");
    }

    //---- "20241231", "20241231120000[-3:BRT]".
    private static Optional<LocalDate> date(String raw) {
        if (raw.length() < 8)
            return Optional.empty();
        try {
            return Optional.of(LocalDate.of(Integer.parseInt(raw.substring(0, 4)), Integer.parseInt(raw.substring(4, 6)), Integer.parseInt(raw.substring(6, 8))));
        } catch (NumberFormatException | java.time.DateTimeException e) {
            return Optional.empty();
        }
    }
}
