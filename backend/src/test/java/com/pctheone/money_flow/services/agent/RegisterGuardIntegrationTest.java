package com.pctheone.money_flow.services.agent;

import com.pctheone.money_flow.entities.OwnerEntity;
import com.pctheone.money_flow.enums.CategoryTypeEnum;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.OnboardingStepEnum;
import com.pctheone.money_flow.repositories.OwnerRepository;
import com.pctheone.money_flow.services.AccountService;
import com.pctheone.money_flow.services.CategoryService;
import com.pctheone.money_flow.services.TransactionCaptureService;
import com.pctheone.money_flow.services.TransactionsService;
import com.pctheone.money_flow.services.agent.tools.RegisterTransactionTool;
import com.pctheone.money_flow.services.capture.OpenAITextClient;
import com.pctheone.money_flow.services.impl.AccountServiceImpl;
import com.pctheone.money_flow.services.impl.CategoryServiceImpl;
import com.pctheone.money_flow.services.impl.TransactionsServiceImpl;
import com.pctheone.money_flow.utils.Json;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

//---- Guardrails P0: register_transaction only saves an amount the owner said, and asks before a large one.
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({CategoryServiceImpl.class, AccountServiceImpl.class, TransactionsServiceImpl.class,
        TransactionCaptureService.class, RegisterTransactionTool.class, OpenAITextClient.class})
public class RegisterGuardIntegrationTest {

    @Autowired OwnerRepository ownerRepository;
    @Autowired CategoryService categoryService;
    @Autowired AccountService accountService;
    @Autowired TransactionsService transactionsService;
    @Autowired TransactionCaptureService transactionCaptureService;
    @Autowired RegisterTransactionTool registerTransaction;

    OpenAITextClient parser;
    Integer ownerId;
    Integer accountId;

    @BeforeEach
    void setUp() {
        OwnerEntity owner = new OwnerEntity();
        owner.setName("guard");
        owner.setEmail("guard-" + UUID.randomUUID() + "@test.local");
        owner.setPasswordHash("x".repeat(60));
        owner.setLanguage("pt");
        owner.setOnboardingStep(OnboardingStepEnum.DONE);
        ownerId = ownerRepository.save(owner).getOwnerId();
        categoryService.addCategory("mercado", CategoryTypeEnum.EXPENSE, ownerId);
        categoryService.addCategory("transporte", CategoryTypeEnum.EXPENSE, ownerId);
        accountId = accountService.addAccount("Nubank", new BigDecimal("100000"), CurrencyEnum.BRL, ownerId).getAccountId();
        parser = Mockito.mock(OpenAITextClient.class);
        ReflectionTestUtils.setField(transactionCaptureService, "openAITextClient", parser);
    }

    //---- What the second model extracts from the agent's sentence, whatever the owner said.
    void parserReads(String amount, String category) {
        Mockito.when(parser.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenReturn(Optional.of(
                "{\"operationType\":\"EXPENSE\",\"category\":\"" + category + "\",\"description\":\"teste\",\"amount\":\"" + amount
                        + "\",\"accountId\":" + accountId + "}"));
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> register(AgentContext context, String sentence, boolean confirmed) {
        return (Map<String, Object>) registerTransaction.execute(Json.MAPPER.valueToTree(
                Map.of("sentence", sentence, "confirmed_large_amount", confirmed)), context);
    }

    int transactions() {
        return transactionsService.listAllTransactions(LocalDate.now().minusDays(1), LocalDate.now().plusDays(1), null, null, ownerId).size();
    }

    @Test
    void anAmountTheOwnerSaidIsRegistered() {
        parserReads("40", "mercado");
        AgentContext context = new AgentContext(ownerId, LocalDate.now(), List.of("gastei quarenta reais no mercado"));

        Map<String, Object> result = register(context, "gastei 40 no mercado", false);

        Assertions.assertEquals("REGISTERED", result.get("status"));
        Assertions.assertEquals(1, transactions());
    }

    @Test
    void anAmountTheOwnerNeverSaidIsRefusedAndNothingIsSaved() {
        parserReads("400", "mercado");
        AgentContext context = new AgentContext(ownerId, LocalDate.now(), List.of("gastei 40 no mercado"));

        Map<String, Object> result = register(context, "gastei 400 no mercado", false);

        Assertions.assertEquals("AMOUNT_NOT_SAID", result.get("status"));
        Assertions.assertEquals(0, transactions());
        Assertions.assertTrue(context.registered().isEmpty());
    }

    @Test
    void aLargeAmountWaitsForTheOwnersYes() {
        parserReads("60000", "transporte");
        AgentContext firstTurn = new AgentContext(ownerId, LocalDate.now(), List.of("gastei 60 mil no carro"));

        Assertions.assertEquals("NEEDS_CONFIRMATION", register(firstTurn, "gastei 60 mil no carro", false).get("status"));
        Assertions.assertEquals(0, transactions());

        AgentContext yes = new AgentContext(ownerId, LocalDate.now(), List.of("sim", "gastei 60 mil no carro"));
        Assertions.assertEquals("REGISTERED", register(yes, "gastei 60 mil no carro", true).get("status"));
        Assertions.assertEquals(1, transactions());
    }

    @Test
    void confirmingDoesNotSkipTheAmountCheck() {
        parserReads("90000", "transporte");
        AgentContext context = new AgentContext(ownerId, LocalDate.now(), List.of("sim", "gastei 60 mil no carro"));

        Assertions.assertEquals("AMOUNT_NOT_SAID", register(context, "gastei 90 mil no carro", true).get("status"));
        Assertions.assertEquals(0, transactions());
    }
}
