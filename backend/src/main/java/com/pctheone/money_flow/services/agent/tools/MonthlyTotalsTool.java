package com.pctheone.money_flow.services.agent.tools;

import com.pctheone.money_flow.services.AccountService;
import com.pctheone.money_flow.services.TransactionsService;
import com.pctheone.money_flow.services.agent.AgentContext;
import com.pctheone.money_flow.services.agent.AgentTool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static com.pctheone.money_flow.services.agent.ToolSchemas.*;

//---- "Em que mês eu gastei mais este ano?", "gastei mais que no mês passado?": income and expense month by month.
@Component
public class MonthlyTotalsTool implements AgentTool {

    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("yyyy-MM");

    @Autowired
    TransactionsService transactionsService;

    @Autowired
    AccountService accountService;

    @Override
    public String name() {
        return "monthly_totals";
    }

    @Override
    public String description() {
        return "Income and expense totals month by month for a period. Use it to compare months or find the month with "
                + "the highest spending. Months without transactions are left out.";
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

        List<Map<String, Object>> perCurrency = OwnerCurrencies.of(accountService, ownerId).stream()
                .map(currency -> Map.<String, Object>of(
                        "currency", currency.name(),
                        "months", transactionsService.monthlyIncomeExpense(start, end, null, currency, ownerId).stream()
                                .map(month -> Map.of(
                                        "month", month.getMonth().format(MONTH),
                                        "income", month.getIncome(),
                                        "expense", month.getExpense()))
                                .toList()))
                .toList();
        return Map.of("start_date", start.toString(), "end_date", end.toString(), "by_currency", perCurrency);
    }
}
