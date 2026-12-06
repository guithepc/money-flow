package com.pctheone.money_flow.services.agent.tools;

import com.pctheone.money_flow.dto.PortfolioPositionView;
import com.pctheone.money_flow.services.PortfolioQueryService;
import com.pctheone.money_flow.services.agent.AgentContext;
import com.pctheone.money_flow.services.agent.AgentTool;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.pctheone.money_flow.services.agent.ToolSchemas.object;

//---- "Como está meu Bitcoin?". The portfolio itself comes with PCT-117; until it is deployed the tool says so.
@Component
public class InvestmentPositionsTool implements AgentTool {

    @Autowired
    ObjectProvider<PortfolioQueryService> portfolioQueryService;

    @Override
    public String name() {
        return "investment_positions";
    }

    @Override
    public String description() {
        return "The owner's investment positions (e.g. Bitcoin, CDI): quantity, amount invested, current value in BRL "
                + "(and EUR when available), profit since the first purchase and when the price was taken (Lisbon time). "
                + "Values are before income tax. A null value means there is no quote or exchange rate yet; "
                + "priced_at null means it was never priced. Returns by month or year are not available.";
    }

    @Override
    public Map<String, Object> parameters() {
        return object(Map.of());
    }

    @Override
    public Object execute(JsonNode arguments, AgentContext context) {
        PortfolioQueryService service = portfolioQueryService.getIfAvailable();
        if (service == null)
            return Map.of("available", false, "reason", "The investment portfolio is not available in this version yet.");
        List<PortfolioPositionView> positions = service.positions(context.ownerId());
        return Map.of("available", true, "positions", positions.stream().map(InvestmentPositionsTool::toMap).toList());
    }

    private static Map<String, Object> toMap(PortfolioPositionView p) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("asset", p.asset());
        row.put("label", p.label());
        row.put("quantity", p.quantity());
        row.put("invested_brl", p.investedBrl());
        row.put("current_value_brl", p.currentValueBrl());
        row.put("current_value_eur", p.currentValueEur());
        row.put("profit_brl", p.profitBrl());
        row.put("profit_percent", p.profitPercent());
        row.put("priced_at", p.pricedAt() == null ? null : p.pricedAt().toString());
        return row;
    }
}
