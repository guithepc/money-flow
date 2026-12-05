package com.pctheone.money_flow.services.agent.tools;

import com.pctheone.money_flow.dto.AmountAndCategoryDTO;
import com.pctheone.money_flow.services.AccountService;
import com.pctheone.money_flow.services.TransactionsService;
import com.pctheone.money_flow.services.agent.AgentContext;
import com.pctheone.money_flow.services.agent.AgentTool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.pctheone.money_flow.services.agent.ToolSchemas.*;

//---- "Com o que eu mais gastei este mês / este ano?": totals and the categories ranked by amount spent.
@Component
public class SpendingSummaryTool implements AgentTool {

    static final int TOP_CATEGORIES = 10;

    @Autowired
    TransactionsService transactionsService;

    @Autowired
    AccountService accountService;

    @Override
    public String name() {
        return "spending_summary";
    }

    @Override
    public String description() {
        return "Total spent, total received and the expense categories ranked by amount, for a period. "
                + "Use it for questions like 'what did I spend the most on this month/year', 'how much did I spend in November'.";
    }

    @Override
    public Map<String, Object> parameters() {
        return object(Map.of(
                "start_date", date("First day of the period, inclusive"),
                "end_date", date("Last day of the period, inclusive")));
    }

    @Override
    public Object execute(JsonNode arguments, AgentContext context) {
        LocalDate start = requiredDate(arguments, "start_date");
        LocalDate end = requiredDate(arguments, "end_date");
        checkRange(start, end);
        Integer ownerId = context.ownerId();

        List<Map<String, Object>> perCurrency = OwnerCurrencies.of(accountService, ownerId).stream().map(currency -> {
            BigDecimal spent = transactionsService.totalSpentByTime(start, end, null, currency, ownerId);
            BigDecimal received = transactionsService.totalIncomeByTime(start, end, null, currency, ownerId);
            List<AmountAndCategoryDTO> categories = transactionsService.totalSpentInMonthByCategoryDesc(start, end, null, currency, ownerId);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("currency", currency.name());
            row.put("total_spent", spent);
            row.put("total_received", received);
            row.put("net", received.subtract(spent));
            row.put("top_expense_categories", categories.stream().limit(TOP_CATEGORIES).map(c -> Map.of(
                    "category", c.getCategoryDescription(),
                    "amount", c.getTotal(),
                    "share_percent", share(c.getTotal(), spent))).toList());
            return row;
        }).toList();

        return Map.of("start_date", start.toString(), "end_date", end.toString(), "by_currency", perCurrency);
    }

    static BigDecimal share(BigDecimal part, BigDecimal whole) {
        if (whole == null || whole.signum() == 0)
            return BigDecimal.ZERO;
        return part.multiply(BigDecimal.valueOf(100)).divide(whole, 1, RoundingMode.HALF_UP);
    }
}
