package com.pctheone.money_flow.services.statementimport;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

//---- Low-level helpers shared by the parsers: decoding, CSV splitting and amounts written the Brazilian,
//---- Portuguese or English way.
final class StatementText {

    private StatementText() {}

    //---- Brazilian banks still export OFX/CSV in Windows-1252: anything that isn't valid UTF-8 is read as that.
    static String decode(byte[] bytes) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            return text.startsWith("﻿") ? text.substring(1) : text;
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("windows-1252"));
        }
    }

    //---- Lower case, no accents, no surrounding quotes or spaces: "Descrição" -> "descricao".
    static String key(String header) {
        String stripped = Normalizer.normalize(header == null ? "" : header, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return stripped.replace("\"", "").trim().toLowerCase(Locale.ROOT);
    }

    //---- RFC 4180-ish: quoted fields may hold the delimiter, doubled quotes and line breaks.
    static List<List<String>> csv(String text) {
        String firstLine = text.lines().filter(l -> !l.isBlank()).findFirst().orElse("");
        char delimiter = count(firstLine, ';') > count(firstLine, ',') ? ';' : ',';
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == delimiter) {
                row.add(field.toString().trim());
                field.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n')
                    i++;
                row.add(field.toString().trim());
                field.setLength(0);
                if (row.stream().anyMatch(f -> !f.isEmpty()))
                    rows.add(row);
                row = new ArrayList<>();
            } else {
                field.append(c);
            }
        }
        row.add(field.toString().trim());
        if (row.stream().anyMatch(f -> !f.isEmpty()))
            rows.add(row);
        return rows;
    }

    private static int count(String s, char c) {
        return (int) s.chars().filter(ch -> ch == c).count();
    }

    //---- "-1.234,56", "1,234.56", "-45.90", "12,5", "R$ 10,00", "€-3.20". The last separator followed by one or two
    //---- digits is the decimal one; any other separator is grouping.
    static Optional<BigDecimal> amount(String raw) {
        if (raw == null)
            return Optional.empty();
        String s = raw.replaceAll("[^0-9,.\\-+]", "");
        if (s.isEmpty() || s.equals("-") || s.equals("+"))
            return Optional.empty();
        boolean negative = s.startsWith("-") || raw.trim().startsWith("(");
        s = s.replace("-", "").replace("+", "");
        int lastSeparator = Math.max(s.lastIndexOf(','), s.lastIndexOf('.'));
        String integerPart = s;
        String decimalPart = "";
        if (lastSeparator >= 0) {
            String tail = s.substring(lastSeparator + 1);
            boolean onlyThisKind = s.indexOf(s.charAt(lastSeparator)) == lastSeparator;
            boolean otherKindBefore = s.substring(0, lastSeparator).indexOf(s.charAt(lastSeparator) == ',' ? '.' : ',') >= 0;
            if (tail.length() <= 2 || otherKindBefore || (onlyThisKind && tail.length() != 3)) {
                integerPart = s.substring(0, lastSeparator);
                decimalPart = tail;
            }
        }
        integerPart = integerPart.replace(",", "").replace(".", "");
        if (integerPart.isEmpty())
            integerPart = "0";
        try {
            BigDecimal value = new BigDecimal(decimalPart.isEmpty() ? integerPart : integerPart + "." + decimalPart);
            return Optional.of(negative ? value.negate() : value);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
