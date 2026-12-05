package com.pctheone.money_flow.services.agent.tools;

import com.pctheone.money_flow.dto.AccountDTO;
import com.pctheone.money_flow.services.AccountService;
import com.pctheone.money_flow.services.agent.AgentContext;
import com.pctheone.money_flow.services.agent.AgentTool;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static com.pctheone.money_flow.services.agent.ToolSchemas.object;

//---- "Quanto eu tenho no Nubank?", "qual meu saldo?". Accounts go out by name: the model never sees their ids.
@Component
public class AccountBalancesTool implements AgentTool {

    @Autowired
    AccountService accountService;

    @Override
    public String name() {
        return "account_balances";
    }

    @Override
    public String description() {
        return "Current balance of each of the owner's accounts and the total per currency.";
    }

    @Override
    public Map<String, Object> parameters() {
        return object(Map.of());
    }

    @Override
    public Object execute(JsonNode arguments, AgentContext context) {
        List<AccountDTO> accounts = accountService.listAllAccounts(context.ownerId());
        Map<String, BigDecimal> totals = accounts.stream().collect(Collectors.groupingBy(a -> a.getCurrency().name(),
                TreeMap::new, Collectors.reducing(BigDecimal.ZERO, AccountDTO::getAmount, BigDecimal::add)));
        return Map.of(
                "accounts", accounts.stream().map(a -> Map.of(
                        "name", a.getDescription(),
                        "currency", a.getCurrency().name(),
                        "balance", a.getAmount())).toList(),
                "total_by_currency", totals);
    }
}
