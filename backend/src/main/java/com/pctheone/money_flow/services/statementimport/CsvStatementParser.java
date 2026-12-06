package com.pctheone.money_flow.services.statementimport;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

//---- One profile per bank CSV, recognised by its header. English and Portuguese headers both work.
//----   Revolut:        Type,Product,Started Date,Completed Date,Description,Amount,Fee,Currency,State,Balance
//----   Nubank conta:   Data,Valor,Identificador,Descrição          (dd/MM/yyyy, signed amount)
//----   Nubank cartão:  date,title,amount                           (yyyy-MM-dd, positive = purchase)
final class CsvStatementParser {

    private static final DateTimeFormatter BR_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    //---- Revolut states that never moved money.
    private static final Set<String> NOT_COMPLETED = Set.of("pending", "reverted", "declined", "failed",
            "pendente", "revertido", "revertida", "recusado", "recusada", "falhado", "falhada", "cancelado", "cancelada");

    private CsvStatementParser() {}

    static Optional<ParsedStatement> parse(String text) {
        List<List<String>> rows = StatementText.csv(text);
        if (rows.size() < 2)
            return Optional.empty();
        Map<String, Integer> header = IntStream.range(0, rows.getFirst().size()).boxed()
                .collect(Collectors.toMap(i -> StatementText.key(rows.getFirst().get(i)), Function.identity(), (a, b) -> a));
        List<List<String>> body = rows.subList(1, rows.size());

        if (has(header, "product", "produto") && has(header, "balance", "saldo") && has(header, "amount", "montante", "valor"))
            return Optional.of(revolut(header, body));
        if (header.containsKey("identificador") && header.containsKey("valor") && header.containsKey("data"))
            return Optional.of(nubankAccount(header, body));
        if (header.containsKey("date") && header.containsKey("title") && header.containsKey("amount"))
            return Optional.of(nubankCard(header, body));
        return Optional.empty();
    }

    private static ParsedStatement revolut(Map<String, Integer> header, List<List<String>> body) {
        int type = index(header, "type", "tipo");
        int started = index(header, "started date", "data de inicio");
        int completed = index(header, "completed date", "data de conclusao");
        int description = index(header, "description", "descricao");
        int amount = index(header, "amount", "montante", "valor");
        int fee = index(header, "fee", "comissao", "taxa", "tarifa");
        int currency = index(header, "currency", "moeda");
        int state = index(header, "state", "estado");
        int balance = index(header, "balance", "saldo");

        record Row(String sortKey, ParsedStatement.Line line, BigDecimal balance) {}
        List<Row> parsed = new ArrayList<>();
        int skipped = 0;
        for (List<String> row : body) {
            if (state >= 0 && NOT_COMPLETED.contains(StatementText.key(cell(row, state)))) {
                skipped++;
                continue;
            }
            String when = !cell(row, completed).isEmpty() ? cell(row, completed) : cell(row, started);
            BigDecimal net = StatementText.amount(cell(row, amount))
                    .orElseThrow(() -> new StatementParseException("Revolut line without a readable amount"))
                    .subtract(StatementText.amount(cell(row, fee)).orElse(BigDecimal.ZERO));
            if (net.signum() == 0)
                continue;
            LocalDate date = isoDate(when).orElseThrow(() -> new StatementParseException("Revolut line without a readable date"));
            String cur = cell(row, currency).isEmpty() ? null : cell(row, currency).toUpperCase(Locale.ROOT);
            parsed.add(new Row(when, new ParsedStatement.Line(date, cell(row, description), net, cur, cell(row, type).toUpperCase(Locale.ROOT)),
                    StatementText.amount(cell(row, balance)).orElse(null)));
        }
        if (parsed.isEmpty())
            throw new StatementParseException("Revolut file has no completed transactions");

        //---- Revolut exports oldest first, but not always: order by the timestamp, then check the running balance,
        //---- one chain per currency (a multi-currency export interleaves pockets).
        parsed.sort(Comparator.comparing(Row::sortKey));
        ParsedStatement.Reconciliation reconciliation = ParsedStatement.Reconciliation.OK;
        Map<String, List<Row>> byCurrency = parsed.stream().collect(Collectors.groupingBy(r -> String.valueOf(r.line().currency()), java.util.LinkedHashMap::new, Collectors.toList()));
        for (List<Row> chain : byCurrency.values()) {
            for (int i = 1; i < chain.size(); i++) {
                BigDecimal previous = chain.get(i - 1).balance();
                BigDecimal current = chain.get(i).balance();
                if (previous == null || current == null || previous.add(chain.get(i).line().amount()).compareTo(current) != 0) {
                    reconciliation = ParsedStatement.Reconciliation.MISMATCH;
                    break;
                }
            }
        }
        //---- Opening/closing only make sense for a single currency.
        BigDecimal opening = null;
        BigDecimal closing = null;
        if (byCurrency.size() == 1) {
            Row first = parsed.getFirst();
            Row last = parsed.getLast();
            if (first.balance() != null && last.balance() != null) {
                opening = first.balance().subtract(first.line().amount());
                closing = last.balance();
            }
        }
        return new ParsedStatement(StatementFormat.REVOLUT_CSV, parsed.stream().map(Row::line).toList(), reconciliation, opening, closing, skipped);
    }

    private static ParsedStatement nubankAccount(Map<String, Integer> header, List<List<String>> body) {
        int date = header.get("data");
        int amount = header.get("valor");
        int description = index(header, "descricao", "description");
        List<ParsedStatement.Line> lines = new ArrayList<>();
        for (List<String> row : body) {
            LocalDate when = brDate(cell(row, date)).orElseThrow(() -> new StatementParseException("Nubank line without a readable date"));
            BigDecimal value = StatementText.amount(cell(row, amount)).orElseThrow(() -> new StatementParseException("Nubank line without a readable amount"));
            if (value.signum() != 0)
                lines.add(new ParsedStatement.Line(when, cell(row, description), value, "BRL", null));
        }
        if (lines.isEmpty())
            throw new StatementParseException("Nubank file has no transactions");
        return new ParsedStatement(StatementFormat.NUBANK_ACCOUNT_CSV, lines, ParsedStatement.Reconciliation.UNAVAILABLE, null, null, 0);
    }

    //---- Card bill: a purchase is positive, a payment or refund negative. Flipped so that money out is negative everywhere.
    private static ParsedStatement nubankCard(Map<String, Integer> header, List<List<String>> body) {
        int date = header.get("date");
        int title = header.get("title");
        int amount = header.get("amount");
        List<ParsedStatement.Line> lines = new ArrayList<>();
        for (List<String> row : body) {
            LocalDate when = isoDate(cell(row, date)).orElseThrow(() -> new StatementParseException("Nubank card line without a readable date"));
            BigDecimal value = StatementText.amount(cell(row, amount)).orElseThrow(() -> new StatementParseException("Nubank card line without a readable amount"));
            if (value.signum() != 0)
                lines.add(new ParsedStatement.Line(when, cell(row, title), value.negate(), "BRL", null));
        }
        if (lines.isEmpty())
            throw new StatementParseException("Nubank card file has no transactions");
        return new ParsedStatement(StatementFormat.NUBANK_CARD_CSV, lines, ParsedStatement.Reconciliation.UNAVAILABLE, null, null, 0);
    }

    private static boolean has(Map<String, Integer> header, String... names) {
        return index(header, names) >= 0;
    }

    private static int index(Map<String, Integer> header, String... names) {
        for (String name : names)
            if (header.containsKey(name))
                return header.get(name);
        return -1;
    }

    private static String cell(List<String> row, int index) {
        return index >= 0 && index < row.size() ? row.get(index) : "";
    }

    //---- "2024-01-15" or "2024-01-15 10:23:45".
    private static Optional<LocalDate> isoDate(String raw) {
        if (raw.length() < 10)
            return Optional.empty();
        try {
            return Optional.of(LocalDate.parse(raw.substring(0, 10)));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    private static Optional<LocalDate> brDate(String raw) {
        try {
            return Optional.of(LocalDate.parse(raw.trim(), BR_DATE));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }
}
