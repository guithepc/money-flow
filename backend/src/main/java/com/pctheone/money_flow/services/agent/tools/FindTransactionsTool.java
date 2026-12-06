package com.pctheone.money_flow.services.agent.tools;

import com.pctheone.money_flow.dto.TransactionDTO;
import com.pctheone.money_flow.enums.OperationTypeEnum;
import com.pctheone.money_flow.services.TransactionsService;
import com.pctheone.money_flow.services.agent.AgentContext;
import com.pctheone.money_flow.services.agent.AgentTool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static com.pctheone.money_flow.services.agent.ToolSchemas.*;

//---- "Quanto gastei com iFood este mês?", "quais foram meus últimos gastos?": search by text, category and type.
@Component
public class FindTransactionsTool implements AgentTool {

    static final int MAX_ITEMS = 20;

    @Autowired
    TransactionsService transactionsService;

    @Override
    public String name() {
        return "find_transactions";
    }

    @Override
    public String description() {
        return "Lists the owner's transactions in a period, newest first, optionally filtered by a text found in the "
                + "description or category (accents and case ignored) and by type. Returns the count and the total per "
                + "currency of everything that matched, plus up to " + MAX_ITEMS + " items. 'number' is the "
                + "transaction number the owner sees in the app.";
    }

    @Override
    public boolean returnsUntrustedText() {
        return true;
    }

    @Override
    public Map<String, Object> parameters() {
        return object(Map.of(
                "start_date", date("First day of the period, inclusive"),
                "end_date", date("Last day of the period, inclusive"),
                "text", nullableString("Word to look for in description or category, e.g. 'ifood', 'mercado'; null for all"),
                "operation_type", nullableEnum("EXPENSE, INCOME or null for both", List.of("EXPENSE", "INCOME"))));
    }

    @Override
    public Object execute(JsonNode arguments, AgentContext context) {
        LocalDate start = requiredDate(arguments, "start_date");
        LocalDate end = requiredDate(arguments, "end_date");
        checkRange(start, end);
        Optional<String> text = text(arguments, "text").map(FindTransactionsTool::fold);
        Optional<OperationTypeEnum> type = text(arguments, "operation_type").map(OperationTypeEnum::valueOf);

        List<TransactionDTO> matched = transactionsService.listAllTransactions(start, end, null, null, context.ownerId()).stream()
                .filter(t -> type.isEmpty() || t.getOperationType() == type.get())
                .filter(t -> text.isEmpty() || fold(t.getDescription()).contains(text.get()) || fold(t.getCategoryDescription()).contains(text.get()))
                .sorted(Comparator.comparing(TransactionDTO::getDate).thenComparing(TransactionDTO::getDisplayNumber,
                        Comparator.nullsFirst(Comparator.naturalOrder())).reversed())
                .toList();

        Map<String, BigDecimal> totals = matched.stream().collect(Collectors.groupingBy(
                t -> t.getCurrency().name() + " " + t.getOperationType().name(), TreeMap::new,
                Collectors.reducing(BigDecimal.ZERO, TransactionDTO::getAmount, BigDecimal::add)));

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", matched.size());
        result.put("totals", totals);
        result.put("items", matched.stream().limit(MAX_ITEMS).map(t -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("number", t.getDisplayNumber());
            item.put("date", t.getDate().toString());
            item.put("type", t.getOperationType().name());
            item.put("description", t.getDescription());
            item.put("category", t.getCategoryDescription());
            item.put("amount", t.getAmount());
            item.put("currency", t.getCurrency().name());
            return item;
        }).toList());
        result.put("truncated", matched.size() > MAX_ITEMS);
        return result;
    }

    //---- "Açaí" and "acai" match.
    static String fold(String value) {
        if (value == null)
            return "";
        return Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
    }
}
