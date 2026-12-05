package com.pctheone.money_flow.services.statementimport;

import com.pctheone.money_flow.dto.CategoryDTO;
import com.pctheone.money_flow.entities.CategoryRuleEntity;
import com.pctheone.money_flow.entities.StatementImportRowEntity.CategorySource;
import com.pctheone.money_flow.enums.CategoryTypeEnum;
import com.pctheone.money_flow.enums.OperationTypeEnum;
import com.pctheone.money_flow.repositories.CategoryRuleRepository;
import com.pctheone.money_flow.services.capture.OpenAITextClient;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.core.io.ClassPathResource;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public class StatementCategorizerTest {

    static final int MERCADO = 1, TRANSPORTE = 2, LAZER = 3, SALARIO = 10;
    static final List<CategoryDTO> CATEGORIES = List.of(
            new CategoryDTO("Mercado", MERCADO, CategoryTypeEnum.EXPENSE),
            new CategoryDTO("Transporte", TRANSPORTE, CategoryTypeEnum.EXPENSE),
            new CategoryDTO("Lazer", LAZER, CategoryTypeEnum.EXPENSE),
            new CategoryDTO("Salário", SALARIO, CategoryTypeEnum.INCOME));

    StatementCategorizer categorizer;
    CategoryRuleRepository rules;
    OpenAITextClient llm;

    @BeforeEach
    void setUp() {
        categorizer = new StatementCategorizer();
        rules = Mockito.mock(CategoryRuleRepository.class);
        llm = Mockito.mock(OpenAITextClient.class);
        categorizer.categoryRuleRepository = rules;
        categorizer.openAITextClient = llm;
        categorizer.prompt = new ClassPathResource("prompts/statement-categorizer.txt");
    }

    @Test
    void layersGoRulesThenHistoryThenLlm() {
        //---- The INCOME rule for NETFLIX must not touch the expense line.
        Mockito.when(rules.findByOwnerId(7)).thenReturn(List.of(rule("PINGO DOCE", MERCADO), rule("MB WAY TRF ANA", null), rule("NETFLIX", null, OperationTypeEnum.INCOME)));
        Mockito.when(llm.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenReturn(Optional.of("""
                {"items": [{"key": "NETFLIX", "category": "lazer", "confidence": 0.95},
                           {"key": "MB WAY TRF JOAO S", "category": "Lazer", "confidence": 0.2},
                           {"key": "ACME", "category": "Mercado", "confidence": 0.99}]}"""));
        List<StatementCategorizer.PastTransaction> history = List.of(
                new StatementCategorizer.PastTransaction("Uber trip", TRANSPORTE, OperationTypeEnum.EXPENSE, 4),
                new StatementCategorizer.PastTransaction("UBER TRIP 1234", LAZER, OperationTypeEnum.EXPENSE, 1));

        Map<String, StatementCategorizer.Suggestion> result = categorizer.categorize(7, List.of(
                candidate("PINGO DOCE LISBOA", OperationTypeEnum.EXPENSE),
                candidate("MB WAY TRF ANA", OperationTypeEnum.EXPENSE),
                candidate("UBER TRIP", OperationTypeEnum.EXPENSE),
                candidate("NETFLIX", OperationTypeEnum.EXPENSE),
                candidate("MB WAY TRF JOAO S", OperationTypeEnum.EXPENSE),
                candidate("ACME", OperationTypeEnum.INCOME)), CATEGORIES, history);

        //---- Rule by whole-word prefix.
        Assertions.assertEquals(new StatementCategorizer.Suggestion(MERCADO, CategorySource.RULE, false, MERCADO), result.get("EXPENSE|PINGO DOCE LISBOA"));
        //---- A "skip" rule: the user said this is a transfer of their own.
        Assertions.assertTrue(result.get("EXPENSE|MB WAY TRF ANA").skip());
        //---- History agrees 4 out of 5 times.
        Assertions.assertEquals(new StatementCategorizer.Suggestion(TRANSPORTE, CategorySource.HISTORY, false, TRANSPORTE), result.get("EXPENSE|UBER TRIP"));
        //---- LLM sure -> applied; unsure -> only offered as the first button.
        Assertions.assertEquals(new StatementCategorizer.Suggestion(LAZER, CategorySource.LLM, false, LAZER), result.get("EXPENSE|NETFLIX"));
        Assertions.assertEquals(new StatementCategorizer.Suggestion(null, null, false, LAZER), result.get("EXPENSE|MB WAY TRF JOAO S"));
        //---- An expense category never goes on income, however sure the model is.
        Assertions.assertNull(result.get("INCOME|ACME").categoryId());
        Assertions.assertNull(result.get("INCOME|ACME").guessCategoryId());
    }

    @Test
    void llmFailureTurnsIntoQuestions() {
        Mockito.when(rules.findByOwnerId(7)).thenReturn(List.of());
        Mockito.when(llm.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenThrow(new RuntimeException("timeout"));

        Map<String, StatementCategorizer.Suggestion> result = categorizer.categorize(7, List.of(candidate("NETFLIX", OperationTypeEnum.EXPENSE)), CATEGORIES, List.of());

        Assertions.assertNull(result.get("EXPENSE|NETFLIX").categoryId());
    }

    @Test
    void historyWithoutAgreementIsNotApplied() {
        Mockito.when(rules.findByOwnerId(7)).thenReturn(List.of());
        Mockito.when(llm.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenReturn(Optional.empty());
        List<StatementCategorizer.PastTransaction> history = List.of(
                new StatementCategorizer.PastTransaction("Amazon", MERCADO, OperationTypeEnum.EXPENSE, 2),
                new StatementCategorizer.PastTransaction("AMAZON", LAZER, OperationTypeEnum.EXPENSE, 2));

        Map<String, StatementCategorizer.Suggestion> result = categorizer.categorize(7, List.of(candidate("AMAZON", OperationTypeEnum.EXPENSE)), CATEGORIES, history);

        Assertions.assertNull(result.get("EXPENSE|AMAZON").categoryId());
    }

    private static StatementCategorizer.Candidate candidate(String key, OperationTypeEnum type) {
        return new StatementCategorizer.Candidate(key, key.toLowerCase(), type);
    }

    private static CategoryRuleEntity rule(String key, Integer categoryId) {
        return rule(key, categoryId, OperationTypeEnum.EXPENSE);
    }

    private static CategoryRuleEntity rule(String key, Integer categoryId, OperationTypeEnum type) {
        CategoryRuleEntity rule = new CategoryRuleEntity();
        rule.setOperationType(type);
        rule.setMerchantKey(key);
        rule.setCategoryId(categoryId);
        return rule;
    }
}
