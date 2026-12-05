package com.pctheone.money_flow.services.agent;

import com.pctheone.money_flow.entities.OwnerEntity;
import com.pctheone.money_flow.enums.CategoryTypeEnum;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.OnboardingStepEnum;
import com.pctheone.money_flow.repositories.OwnerRepository;
import com.pctheone.money_flow.services.AccountService;
import com.pctheone.money_flow.services.CategoryService;
import com.pctheone.money_flow.services.TransactionsService;
import com.pctheone.money_flow.services.agent.tools.AccountBalancesTool;
import com.pctheone.money_flow.services.agent.tools.CreateCategoryTool;
import com.pctheone.money_flow.services.agent.tools.FindTransactionsTool;
import com.pctheone.money_flow.services.agent.tools.InvestmentPositionsTool;
import com.pctheone.money_flow.services.agent.tools.MonthlyTotalsTool;
import com.pctheone.money_flow.services.agent.tools.SpendingSummaryTool;
import com.pctheone.money_flow.services.impl.AccountServiceImpl;
import com.pctheone.money_flow.services.impl.CategoryServiceImpl;
import com.pctheone.money_flow.services.impl.TransactionsServiceImpl;
import com.pctheone.money_flow.utils.Json;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

//---- The read tools against a real database: per-currency totals, ranking, search, and no data from other owners.
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({CategoryServiceImpl.class, AccountServiceImpl.class, TransactionsServiceImpl.class,
        SpendingSummaryTool.class, MonthlyTotalsTool.class, FindTransactionsTool.class, AccountBalancesTool.class,
        InvestmentPositionsTool.class, CreateCategoryTool.class})
public class AgentToolsIntegrationTest {

    @Autowired OwnerRepository ownerRepository;
    @Autowired CategoryService categoryService;
    @Autowired AccountService accountService;
    @Autowired TransactionsService transactionsService;
    @Autowired SpendingSummaryTool spendingSummary;
    @Autowired MonthlyTotalsTool monthlyTotals;
    @Autowired FindTransactionsTool findTransactions;
    @Autowired AccountBalancesTool accountBalances;
    @Autowired InvestmentPositionsTool investmentPositions;
    @Autowired CreateCategoryTool createCategory;

    Integer ownerId;
    AgentContext context;
    String today;

    @BeforeEach
    void setUp() {
        ownerId = createOwner("agent");
        Integer otherOwnerId = createOwner("other");
        categoryService.addCategory("mercado", CategoryTypeEnum.EXPENSE, ownerId);
        categoryService.addCategory("restaurantes", CategoryTypeEnum.EXPENSE, ownerId);
        categoryService.addCategory("salario", CategoryTypeEnum.INCOME, ownerId);
        Integer nubank = accountService.addAccount("Nubank", new BigDecimal("500"), CurrencyEnum.BRL, ownerId).getAccountId();
        Integer revolut = accountService.addAccount("Revolut", new BigDecimal("1000"), CurrencyEnum.EUR, ownerId).getAccountId();
        transactionsService.registerExpense(ownerId, "mercado", nubank, "30", "feira");
        transactionsService.registerExpense(ownerId, "restaurantes", nubank, "90", "iFood pizza");
        transactionsService.registerExpense(ownerId, "mercado", revolut, "7", "Lidl açaí");
        transactionsService.registerIncome(ownerId, "salario", nubank, "1000", "salario");

        categoryService.addCategory("mercado", CategoryTypeEnum.EXPENSE, otherOwnerId);
        Integer otherAccount = accountService.addAccount("Outro", new BigDecimal("9999"), CurrencyEnum.BRL, otherOwnerId).getAccountId();
        transactionsService.registerExpense(otherOwnerId, "mercado", otherAccount, "5000", "segredo");

        context = new AgentContext(ownerId, LocalDate.now());
        today = LocalDate.now().toString();
    }

    @Test
    void spendingSummaryRanksCategoriesPerCurrency() {
        JsonNode result = run(spendingSummary, "{\"start_date\": \"%s\", \"end_date\": \"%s\"}".formatted(today, today));

        JsonNode brl = currency(result.get("by_currency"), "BRL");
        Assertions.assertEquals(0, new BigDecimal("120").compareTo(brl.get("total_spent").decimalValue()));
        Assertions.assertEquals(0, new BigDecimal("1000").compareTo(brl.get("total_received").decimalValue()));
        Assertions.assertEquals("Restaurantes", brl.get("top_expense_categories").get(0).get("category").asString());
        Assertions.assertEquals(0, new BigDecimal("75.0").compareTo(brl.get("top_expense_categories").get(0).get("share_percent").decimalValue()));
        JsonNode eur = currency(result.get("by_currency"), "EUR");
        Assertions.assertEquals(0, new BigDecimal("7").compareTo(eur.get("total_spent").decimalValue()));
        Assertions.assertFalse(result.toString().contains("5000"));
    }

    @Test
    void monthlyTotalsPerCurrency() {
        String firstOfYear = LocalDate.now().withDayOfYear(1).toString();
        JsonNode result = run(monthlyTotals, "{\"start_date\": \"%s\", \"end_date\": \"%s\"}".formatted(firstOfYear, today));

        JsonNode months = currency(result.get("by_currency"), "BRL").get("months");
        Assertions.assertEquals(1, months.size());
        Assertions.assertEquals(0, new BigDecimal("120").compareTo(months.get(0).get("expense").decimalValue()));
    }

    @Test
    void findTransactionsIgnoresAccentsAndCaseAndHidesIds() {
        JsonNode result = run(findTransactions, "{\"start_date\": \"%s\", \"end_date\": \"%s\", \"text\": \"ACAI\", \"operation_type\": null}".formatted(today, today));

        Assertions.assertEquals(1, result.get("count").asInt());
        Assertions.assertEquals("Lidl açaí", result.get("items").get(0).get("description").asString());
        Assertions.assertFalse(result.get("items").get(0).has("id"));

        JsonNode expenses = run(findTransactions, "{\"start_date\": \"%s\", \"end_date\": \"%s\", \"text\": null, \"operation_type\": \"EXPENSE\"}".formatted(today, today));
        Assertions.assertEquals(3, expenses.get("count").asInt());
        Assertions.assertEquals(0, new BigDecimal("120").compareTo(expenses.get("totals").get("BRL EXPENSE").decimalValue()));
    }

    @Test
    void accountBalancesByNameOnly() {
        JsonNode result = run(accountBalances, "{}");

        Assertions.assertEquals(2, result.get("accounts").size());
        Assertions.assertFalse(result.toString().contains("Outro"));
        Assertions.assertFalse(result.get("accounts").get(0).has("id"));
        Assertions.assertTrue(result.get("total_by_currency").has("EUR"));
    }

    @Test
    void investmentsSayWhenThePortfolioIsNotThereYet() {
        Assertions.assertFalse(run(investmentPositions, "{}").get("available").asBoolean());
    }

    @Test
    void createCategoryIsIdempotent() {
        Assertions.assertEquals("CREATED", run(createCategory, "{\"name\": \"Pets\", \"type\": \"EXPENSE\"}").get("status").asString());
        Assertions.assertEquals("ALREADY_EXISTS", run(createCategory, "{\"name\": \"pets\", \"type\": \"EXPENSE\"}").get("status").asString());
    }

    @Test
    void reversedPeriodIsRefused() {
        Assertions.assertThrows(RuntimeException.class,
                () -> run(spendingSummary, "{\"start_date\": \"2026-12-31\", \"end_date\": \"2026-12-01\"}"));
    }

    private JsonNode run(AgentTool tool, String arguments) {
        Object result = tool.execute(Json.MAPPER.readTree(arguments), context);
        return Json.MAPPER.readTree(Json.MAPPER.writeValueAsString(result));
    }

    private static JsonNode currency(JsonNode byCurrency, String currency) {
        for (JsonNode node : byCurrency)
            if (currency.equals(node.get("currency").asString()))
                return node;
        throw new AssertionError("no " + currency + " in " + byCurrency);
    }

    private Integer createOwner(String prefix) {
        String email = prefix + "-" + UUID.randomUUID() + "@agent.test";
        OwnerEntity owner = ownerRepository.save(new OwnerEntity(null, prefix, email, null, "x".repeat(60), null, null, null, OnboardingStepEnum.DONE, null, null, null, null));
        return owner.getOwnerId();
    }
}
