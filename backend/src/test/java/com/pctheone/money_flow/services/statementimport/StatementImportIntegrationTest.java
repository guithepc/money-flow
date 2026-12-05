package com.pctheone.money_flow.services.statementimport;

import com.pctheone.money_flow.config.ClockConfig;
import com.pctheone.money_flow.dto.StatementImportDTO;
import com.pctheone.money_flow.entities.OwnerEntity;
import com.pctheone.money_flow.enums.CategoryTypeEnum;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.OnboardingStepEnum;
import com.pctheone.money_flow.enums.OperationTypeEnum;
import com.pctheone.money_flow.repositories.AccountRepository;
import com.pctheone.money_flow.repositories.CategoryRuleRepository;
import com.pctheone.money_flow.repositories.OwnerRepository;
import com.pctheone.money_flow.repositories.StatementImportRepository;
import com.pctheone.money_flow.repositories.StatementImportRowRepository;
import com.pctheone.money_flow.repositories.TransactionsRepository;
import com.pctheone.money_flow.services.AccountService;
import com.pctheone.money_flow.services.CategoryService;
import com.pctheone.money_flow.services.TransactionsService;
import com.pctheone.money_flow.services.impl.AccountServiceImpl;
import com.pctheone.money_flow.services.impl.CategoryServiceImpl;
import com.pctheone.money_flow.services.impl.TransactionsServiceImpl;
import com.pctheone.money_flow.services.capture.OpenAITextClient;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

//---- The whole review against a real Postgres: upload -> questions -> answers learned -> confirm, then a second
//---- month that is categorized by itself (the "pronto quando" of PCT-118).
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({StatementImportService.class, StatementCategorizer.class, CategoryServiceImpl.class, AccountServiceImpl.class,
        TransactionsServiceImpl.class, ClockConfig.class})
public class StatementImportIntegrationTest {

    @MockitoBean
    OpenAITextClient openAITextClient;

    @MockitoBean
    AiStatementReader aiStatementReader;

    @Autowired StatementImportService service;
    @Autowired OwnerRepository ownerRepository;
    @Autowired AccountService accountService;
    @Autowired AccountRepository accountRepository;
    @Autowired CategoryService categoryService;
    @Autowired TransactionsService transactionsService;
    @Autowired TransactionsRepository transactionsRepository;
    @Autowired StatementImportRepository importRepository;
    @Autowired StatementImportRowRepository rowRepository;
    @Autowired CategoryRuleRepository ruleRepository;

    Integer owner;
    Integer account;
    int mercado, transporte, assinaturas, salario;
    LocalDate today = LocalDate.now();

    @BeforeEach
    void setUp() throws Exception {
        owner = ownerRepository.save(new OwnerEntity(null, "Ana Souza", "import-" + UUID.randomUUID() + "@import.test", "x".repeat(60),
                null, OnboardingStepEnum.DONE, null, null, null)).getOwnerId();
        account = accountService.addAccount("Revolut", BigDecimal.ZERO, CurrencyEnum.EUR, owner).getAccountId();
        mercado = categoryService.addCategory("Mercado", CategoryTypeEnum.EXPENSE, owner).getCategory().getCategoryId();
        transporte = categoryService.addCategory("Transporte", CategoryTypeEnum.EXPENSE, owner).getCategory().getCategoryId();
        assinaturas = categoryService.addCategory("Assinaturas", CategoryTypeEnum.EXPENSE, owner).getCategory().getCategoryId();
        salario = categoryService.addCategory("Salário", CategoryTypeEnum.INCOME, owner).getCategory().getCategoryId();
    }

    @Test
    void firstMonthAsksSecondMonthKnows() throws Exception {
        //---- Said by voice today; the bank shows it too.
        transactionsService.registerExpense(owner, "Mercado", account, "23,45", "mercado");
        Mockito.when(openAITextClient.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenReturn(Optional.of("""
                {"items": [{"key": "NETFLIX COM", "category": "Assinaturas", "confidence": 0.97},
                           {"key": "UBER", "category": "Transporte", "confidence": 0.92},
                           {"key": "MB WAY TRF JOAO S", "category": "Mercado", "confidence": 0.1},
                           {"key": "PINGO DOCE", "category": "Mercado", "confidence": 0.9}]}"""));

        String month1 = revolut(new String[][]{
                {"TOPUP", "0", "Top-Up by *1234", "1000.00"},
                {"CARD_PAYMENT", "0", "Pingo Doce", "-23.45"},
                {"CARD_PAYMENT", "-5", "Pingo Doce", "-30.00"},
                {"CARD_PAYMENT", "-4", "Uber", "-8.10"},
                {"CARD_PAYMENT", "-3", "Netflix.com", "-12.99"},
                {"TRANSFER", "-3", "MB WAY TRF JOAO S", "-15.00"},
                {"TRANSFER", "-2", "MB WAY TRF JOAO S", "-15.00"},
                {"TRANSFER", "-1", "MB WAY TRF JOAO S", "-15.00"},
                {"TRANSFER", "-1", "ACME LDA SALARY", "2000.00"}});
        StatementImportDTO review = service.upload(owner, account, month1.getBytes(StandardCharsets.UTF_8));

        Assertions.assertEquals("REVOLUT_CSV", review.format());
        Assertions.assertEquals("OK", review.reconciliation());
        Assertions.assertEquals(9, review.summary().total());
        Assertions.assertEquals(1, review.summary().transfers());
        Assertions.assertEquals(1, review.summary().duplicates());
        Assertions.assertEquals(3, review.summary().categorized());
        Assertions.assertEquals(4, review.summary().needsAnswer());
        //---- The voice entry ("mercado", 23.45 today) is the bank's Pingo Doce of today: same amount and category.
        StatementImportDTO.Row duplicate = review.rows().stream().filter(r -> "DUPLICATE".equals(r.skipReason())).findFirst().orElseThrow();
        Assertions.assertEquals(0, new BigDecimal("23.45").compareTo(duplicate.amount()));
        //---- Grouped by merchant, the most frequent first, with the model's unsure guess offered first.
        Assertions.assertEquals(2, review.questions().size());
        StatementImportDTO.Question joao = review.questions().getFirst();
        Assertions.assertEquals("MB WAY TRF JOAO S", joao.merchantKey());
        Assertions.assertEquals(3, joao.count());
        Assertions.assertEquals(0, new BigDecimal("45.00").compareTo(joao.total()));
        Assertions.assertEquals(mercado, joao.suggestions().getFirst());

        //---- Not answered yet: confirm refuses.
        ResponseStatusException early = Assertions.assertThrows(ResponseStatusException.class, () -> service.confirm(owner, review.importId(), false, false));
        Assertions.assertEquals(HttpStatus.CONFLICT, early.getStatusCode());

        service.answer(owner, review.importId(), "MB WAY TRF JOAO S", OperationTypeEnum.EXPENSE, null, true, true);
        StatementImportDTO answered = service.answer(owner, review.importId(), "ACME SALARY", OperationTypeEnum.INCOME, salario, false, true);
        Assertions.assertEquals(0, answered.summary().needsAnswer());
        Assertions.assertEquals(2, ruleRepository.findByOwnerId(owner).size());

        StatementImportDTO.ConfirmResult result = service.confirm(owner, review.importId(), false, false);
        Assertions.assertEquals(4, result.imported());
        Assertions.assertEquals(3, result.autoCategorized());
        Assertions.assertEquals(1, result.userCategorized());
        //---- 0 - 23.45 (voice) - 30 - 8.10 - 12.99 + 2000
        Assertions.assertEquals(0, new BigDecimal("1925.46").compareTo(result.newBalance()));
        Assertions.assertTrue(rowRepository.findByImportIdOrderByPositionAsc(review.importId()).isEmpty());
        Assertions.assertEquals(5, transactionsRepository.countByAccount(account, owner));
        Assertions.assertEquals("CONFIRMED", importRepository.findById(review.importId()).orElseThrow().getStatus().name());

        //---- Month two: the model has nothing to add; rules and history do the work.
        Mockito.when(openAITextClient.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenReturn(Optional.empty());
        String month2 = revolut(new String[][]{
                {"CARD_PAYMENT", "30", "Pingo Doce", "-41.20"},
                {"CARD_PAYMENT", "32", "Pingo Doce", "-12.30"},
                {"CARD_PAYMENT", "33", "Uber", "-9.40"},
                {"CARD_PAYMENT", "34", "Netflix.com", "-12.99"},
                {"TRANSFER", "35", "MB WAY TRF JOAO S", "-15.00"},
                {"TRANSFER", "36", "ACME LDA SALARY", "2000.00"}});
        StatementImportDTO second = service.upload(owner, account, month2.getBytes(StandardCharsets.UTF_8));

        Assertions.assertEquals(0, second.summary().needsAnswer());
        Assertions.assertEquals(5, second.summary().categorized());
        Assertions.assertEquals(1, second.summary().transfers());
        Assertions.assertTrue(second.summary().categorized() >= 0.8 * second.summary().toImport());
    }

    @Test
    void reimportingTheSameStatementFindsOnlyDuplicates() throws Exception {
        Mockito.when(openAITextClient.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenReturn(Optional.empty());
        String csv = revolut(new String[][]{{"CARD_PAYMENT", "-3", "Pingo Doce", "-30.00"}, {"CARD_PAYMENT", "-3", "Pingo Doce", "-30.00"}});
        StatementImportDTO first = service.upload(owner, account, csv.getBytes(StandardCharsets.UTF_8));
        service.answer(owner, first.importId(), "PINGO DOCE", OperationTypeEnum.EXPENSE, mercado, false, true);
        service.confirm(owner, first.importId(), false, false);

        StatementImportDTO again = service.upload(owner, account, csv.getBytes(StandardCharsets.UTF_8));

        Assertions.assertEquals(2, again.summary().duplicates());
        Assertions.assertEquals(0, again.summary().toImport());
    }

    @Test
    void correctingAnAutomaticCategoryIsCountedAndLearned() throws Exception {
        Mockito.when(openAITextClient.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenReturn(Optional.of(
                "{\"items\": [{\"key\": \"UBER EATS\", \"category\": \"Transporte\", \"confidence\": 0.9}]}"));
        StatementImportDTO review = service.upload(owner, account, revolut(new String[][]{{"CARD_PAYMENT", "-1", "Uber Eats", "-18.00"}}).getBytes(StandardCharsets.UTF_8));
        Integer rowId = review.rows().getFirst().rowId();
        Assertions.assertEquals("LLM", review.rows().getFirst().categorySource());

        StatementImportDTO edited = service.editRow(owner, review.importId(), rowId, mercado, false, false, true);

        Assertions.assertEquals("USER", edited.rows().getFirst().categorySource());
        Assertions.assertEquals(mercado, ruleRepository.findByOwnerIdAndMerchantKeyAndOperationType(owner, "UBER EATS", OperationTypeEnum.EXPENSE).orElseThrow().getCategoryId());
        Assertions.assertEquals(1, service.confirm(owner, review.importId(), false, false).corrected());
    }

    //---- A PDF/photo whose totals don't add up: warned, imported only when the user insists, and its closing balance
    //---- is never used to set the account balance.
    @Test
    void mismatchNeedsExplicitConsentAndNeverAlignsTheBalance() throws Exception {
        Mockito.when(openAITextClient.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenReturn(Optional.empty());
        byte[] pdf = "%PDF-1.7 fake statement".getBytes(StandardCharsets.US_ASCII);
        Mockito.when(aiStatementReader.read(pdf, AiStatementReader.Kind.PDF)).thenReturn(new ParsedStatement(StatementFormat.PDF,
                List.of(new ParsedStatement.Line(today, "RENDA CASA", new BigDecimal("-700.00"), "EUR", null)),
                ParsedStatement.Reconciliation.MISMATCH, new BigDecimal("1000.00"), new BigDecimal("250.00"), 0));

        StatementImportDTO review = service.upload(owner, account, pdf);
        Assertions.assertEquals("PDF", review.format());
        Assertions.assertEquals("MISMATCH", review.reconciliation());
        Assertions.assertFalse(review.canAlignBalance());
        service.answer(owner, review.importId(), review.questions().getFirst().merchantKey(), OperationTypeEnum.EXPENSE, mercado, false, false);
        Assertions.assertTrue(ruleRepository.findByOwnerId(owner).isEmpty());

        Assertions.assertEquals(HttpStatus.CONFLICT, Assertions.assertThrows(ResponseStatusException.class,
                () -> service.confirm(owner, review.importId(), false, false)).getStatusCode());
        Assertions.assertEquals(HttpStatus.CONFLICT, Assertions.assertThrows(ResponseStatusException.class,
                () -> service.confirm(owner, review.importId(), true, true)).getStatusCode());
        StatementImportDTO.ConfirmResult result = service.confirm(owner, review.importId(), true, false);

        Assertions.assertEquals(0, new BigDecimal("-700.00").compareTo(result.newBalance()));
    }

    //---- Aligning to last month's closing balance keeps what was typed after the statement ended.
    @Test
    void alignedBalanceKeepsWhatMovedAfterTheStatement() throws Exception {
        Mockito.when(openAITextClient.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenReturn(Optional.empty());
        //---- Typed today (after the statement, which ends 10 days ago).
        transactionsService.registerExpense(owner, "Transporte", account, "20", "uber hoje");
        //---- Running balance from 0: closing 970.00.
        String csv = revolut(new String[][]{{"TRANSFER", "-12", "ACME LDA SALARY", "1000.00"}, {"CARD_PAYMENT", "-10", "Pingo Doce", "-30.00"}});
        StatementImportDTO review = service.upload(owner, account, csv.getBytes(StandardCharsets.UTF_8));
        Assertions.assertTrue(review.canAlignBalance());
        service.answer(owner, review.importId(), "ACME SALARY", OperationTypeEnum.INCOME, salario, false, true);
        service.answer(owner, review.importId(), "PINGO DOCE", OperationTypeEnum.EXPENSE, mercado, false, true);

        StatementImportDTO.ConfirmResult result = service.confirm(owner, review.importId(), false, true);

        //---- 970 at the end of the statement, then -20 typed today.
        Assertions.assertEquals(0, new BigDecimal("950.00").compareTo(result.newBalance()));
    }

    //---- A purchase and a refund from the same merchant are separate questions: skipping one leaves the other.
    @Test
    void answersAndRulesArePerDirection() throws Exception {
        Mockito.when(openAITextClient.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenReturn(Optional.empty());
        String csv = revolut(new String[][]{{"CARD_PAYMENT", "-3", "Amazon", "-50.00"}, {"REFUND", "-1", "Amazon", "50.00"}});
        StatementImportDTO review = service.upload(owner, account, csv.getBytes(StandardCharsets.UTF_8));
        Assertions.assertEquals(2, review.questions().size());

        StatementImportDTO afterSkip = service.answer(owner, review.importId(), "AMAZON", OperationTypeEnum.INCOME, null, true, true);

        Assertions.assertEquals(1, afterSkip.summary().needsAnswer());
        Assertions.assertEquals(OperationTypeEnum.EXPENSE, afterSkip.questions().getFirst().operationType());
        Assertions.assertTrue(ruleRepository.findByOwnerIdAndMerchantKeyAndOperationType(owner, "AMAZON", OperationTypeEnum.EXPENSE).isEmpty());
        Assertions.assertNull(ruleRepository.findByOwnerIdAndMerchantKeyAndOperationType(owner, "AMAZON", OperationTypeEnum.INCOME).orElseThrow().getCategoryId());
        //---- An income category can't answer the expense question.
        Assertions.assertEquals(HttpStatus.BAD_REQUEST, Assertions.assertThrows(ResponseStatusException.class,
                () -> service.answer(owner, review.importId(), "AMAZON", OperationTypeEnum.EXPENSE, salario, false, true)).getStatusCode());
    }

    //---- Same amount and day as a voice entry of another category: not hidden as a duplicate.
    @Test
    void sameAmountOfAnotherCategoryIsNotADuplicate() throws Exception {
        transactionsService.registerExpense(owner, "Transporte", account, "5", "metro");
        Mockito.when(openAITextClient.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenReturn(Optional.of(
                "{\"items\": [{\"key\": \"PINGO DOCE\", \"category\": \"Mercado\", \"confidence\": 0.95}]}"));

        StatementImportDTO review = service.upload(owner, account, revolut(new String[][]{{"CARD_PAYMENT", "0", "Pingo Doce", "-5.00"}}).getBytes(StandardCharsets.UTF_8));

        Assertions.assertEquals(0, review.summary().duplicates());
        Assertions.assertEquals(1, review.summary().toImport());
    }

    @Test
    void statementInAnotherCurrencyIsRefused() throws Exception {
        String nubank = "Data,Valor,Identificador,Descrição\n05/11/2024,-45.90,abc,Padaria\n";
        StatementParseException e = Assertions.assertThrows(StatementParseException.class,
                () -> service.upload(owner, account, nubank.getBytes(StandardCharsets.UTF_8)));
        Assertions.assertEquals(StatementParseException.Code.CURRENCY_MISMATCH, e.code());
    }

    @Test
    void discardDropsTheRowsAndAccountDeletionTakesPendingImports() throws Exception {
        Mockito.when(openAITextClient.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenReturn(Optional.empty());
        byte[] csv = revolut(new String[][]{{"CARD_PAYMENT", "-1", "Pingo Doce", "-30.00"}}).getBytes(StandardCharsets.UTF_8);
        StatementImportDTO discarded = service.upload(owner, account, csv);
        service.discard(owner, discarded.importId());
        Assertions.assertTrue(rowRepository.findByImportIdOrderByPositionAsc(discarded.importId()).isEmpty());
        Assertions.assertEquals(HttpStatus.CONFLICT, Assertions.assertThrows(ResponseStatusException.class,
                () -> service.confirm(owner, discarded.importId(), false, false)).getStatusCode());

        StatementImportDTO pending = service.upload(owner, account, csv);
        accountService.deleteAccount(account, owner);
        Assertions.assertTrue(importRepository.findById(pending.importId()).isEmpty());
    }

    @Test
    void anotherOwnersImportIsNotFound() throws Exception {
        Mockito.when(openAITextClient.complete(ArgumentMatchers.anyString(), ArgumentMatchers.anyString())).thenReturn(Optional.empty());
        StatementImportDTO review = service.upload(owner, account, revolut(new String[][]{{"CARD_PAYMENT", "-1", "Pingo Doce", "-30.00"}}).getBytes(StandardCharsets.UTF_8));
        Integer intruder = ownerRepository.save(new OwnerEntity(null, "Eve", "eve-" + UUID.randomUUID() + "@import.test", "x".repeat(60),
                null, OnboardingStepEnum.DONE, null, null, null)).getOwnerId();

        Assertions.assertEquals(HttpStatus.NOT_FOUND, Assertions.assertThrows(ResponseStatusException.class, () -> service.get(intruder, review.importId())).getStatusCode());
        Assertions.assertEquals(HttpStatus.FORBIDDEN, Assertions.assertThrows(ResponseStatusException.class,
                () -> service.upload(intruder, account, "x".getBytes(StandardCharsets.UTF_8))).getStatusCode());
    }

    //---- {type, days from today, description, amount} -> Revolut CSV with a consistent running balance from 0.
    private String revolut(String[][] lines) {
        StringBuilder csv = new StringBuilder("Type,Product,Started Date,Completed Date,Description,Amount,Fee,Currency,State,Balance\n");
        BigDecimal balance = BigDecimal.ZERO;
        //---- Chronological, as the parser will order it, so the running balance chains.
        List<String[]> ordered = new ArrayList<>(List.of(lines));
        ordered.sort(java.util.Comparator.comparingInt(l -> Integer.parseInt(l[1])));
        for (int i = 0; i < ordered.size(); i++) {
            String[] line = ordered.get(i);
            balance = balance.add(new BigDecimal(line[3]));
            String when = today.plusDays(Integer.parseInt(line[1])) + String.format(" 10:00:%02d", i);
            csv.append(line[0]).append(",Current,").append(when).append(',').append(when).append(',').append(line[2]).append(',')
                    .append(line[3]).append(",0.00,EUR,COMPLETED,").append(balance).append('\n');
        }
        return csv.toString();
    }
}
