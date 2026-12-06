package com.pctheone.money_flow.services;

import com.pctheone.money_flow.dto.TransactionCreateRequestDTO;
import com.pctheone.money_flow.dto.TransactionDTO;
import com.pctheone.money_flow.entities.OwnerEntity;
import com.pctheone.money_flow.enums.CategoryTypeEnum;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.OnboardingStepEnum;
import com.pctheone.money_flow.enums.OperationTypeEnum;
import com.pctheone.money_flow.exceptions.CategoryNotFoundException;
import com.pctheone.money_flow.repositories.OwnerRepository;
import com.pctheone.money_flow.services.impl.AccountServiceImpl;
import com.pctheone.money_flow.services.impl.CategoryServiceImpl;
import com.pctheone.money_flow.services.impl.TransactionsServiceImpl;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

//---- Manual entry from the dashboard "+" button.
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({CategoryServiceImpl.class, AccountServiceImpl.class, TransactionsServiceImpl.class})
public class TransactionCreateTest {

    @Autowired
    OwnerRepository ownerRepository;

    @Autowired
    CategoryService categoryService;

    @Autowired
    AccountService accountService;

    @Autowired
    TransactionsService transactionsService;

    Integer owner;
    Integer account;

    @BeforeEach
    void setUp(){
        owner = createOwner("create");
        account = accountService.addAccount("Nubank", new BigDecimal("100"), CurrencyEnum.BRL, owner).getAccountId();
        categoryService.addCategory("mercado", CategoryTypeEnum.EXPENSE, owner);
        categoryService.addCategory("salario", CategoryTypeEnum.INCOME, owner);
    }

    @Test
    void expenseOnAPastDateIsStoredAndTakesFromTheBalance(){
        LocalDate lastWeek = LocalDate.now().minusDays(7);
        TransactionDTO created = transactionsService.createTransaction(new TransactionCreateRequestDTO(
                OperationTypeEnum.EXPENSE, account, categoryId("Mercado"), new BigDecimal("30.50"), lastWeek, "  feira  "), owner);

        Assertions.assertEquals("feira", created.getDescription());
        Assertions.assertEquals(OperationTypeEnum.EXPENSE, created.getOperationType());
        Assertions.assertEquals(CurrencyEnum.BRL, created.getCurrency());
        Assertions.assertEquals(lastWeek, created.getDate());
        Assertions.assertNotNull(created.getDisplayNumber());
        Assertions.assertEquals(0, new BigDecimal("69.50").compareTo(balance()));

        List<TransactionDTO> stored = transactionsService.listAllTransactions(lastWeek, lastWeek, account, null, owner);
        Assertions.assertEquals(1, stored.size());
        Assertions.assertEquals(created.getId(), stored.getFirst().getId());
    }

    @Test
    void incomeAddsToTheBalanceAndBlankDescriptionUsesTheCategory(){
        TransactionDTO created = transactionsService.createTransaction(new TransactionCreateRequestDTO(
                OperationTypeEnum.INCOME, account, categoryId("Salario"), new BigDecimal("200"), LocalDate.now(), "   "), owner);

        Assertions.assertEquals("Salario", created.getDescription());
        Assertions.assertEquals(OperationTypeEnum.INCOME, created.getOperationType());
        Assertions.assertEquals(0, new BigDecimal("300").compareTo(balance()));
    }

    @Test
    void missingDateMeansToday(){
        TransactionDTO created = transactionsService.createTransaction(new TransactionCreateRequestDTO(
                OperationTypeEnum.EXPENSE, account, categoryId("Mercado"), BigDecimal.TEN, null, "pão"), owner);
        Assertions.assertEquals(LocalDate.now(), created.getDate());
    }

    @Test
    void anotherOwnersAccountIsForbidden(){
        Integer intruder = createOwner("intruder");
        categoryService.addCategory("mercado", CategoryTypeEnum.EXPENSE, intruder);
        Integer intruderCategory = categoryService.findByDescription("mercado", intruder).orElseThrow().getCategoryId();

        ResponseStatusException e = Assertions.assertThrows(ResponseStatusException.class, () -> transactionsService.createTransaction(
                new TransactionCreateRequestDTO(OperationTypeEnum.EXPENSE, account, intruderCategory, BigDecimal.TEN, LocalDate.now(), "x"), intruder));
        Assertions.assertEquals(HttpStatus.FORBIDDEN, e.getStatusCode());
        Assertions.assertEquals(0, new BigDecimal("100").compareTo(balance()));
    }

    @Test
    void anotherOwnersCategoryIsRejected(){
        Integer other = createOwner("other");
        categoryService.addCategory("secret", CategoryTypeEnum.EXPENSE, other);
        Integer foreign = categoryService.findByDescription("secret", other).orElseThrow().getCategoryId();

        Assertions.assertThrows(CategoryNotFoundException.class, () -> transactionsService.createTransaction(
                new TransactionCreateRequestDTO(OperationTypeEnum.EXPENSE, account, foreign, BigDecimal.TEN, LocalDate.now(), "x"), owner));
    }

    @Test
    void invalidInputIsRejectedWithoutTouchingTheBalance(){
        Integer mercado = categoryId("Mercado");
        LocalDate today = LocalDate.now();

        assertBadRequest(new TransactionCreateRequestDTO(null, account, mercado, BigDecimal.TEN, today, "x"));
        assertBadRequest(new TransactionCreateRequestDTO(OperationTypeEnum.TRANSFER, account, mercado, BigDecimal.TEN, today, "x"));
        assertBadRequest(new TransactionCreateRequestDTO(OperationTypeEnum.INCOME, account, mercado, BigDecimal.TEN, today, "x"));
        assertBadRequest(new TransactionCreateRequestDTO(OperationTypeEnum.EXPENSE, null, mercado, BigDecimal.TEN, today, "x"));
        assertBadRequest(new TransactionCreateRequestDTO(OperationTypeEnum.EXPENSE, account, null, BigDecimal.TEN, today, "x"));
        assertBadRequest(new TransactionCreateRequestDTO(OperationTypeEnum.EXPENSE, account, mercado, BigDecimal.ZERO, today, "x"));
        assertBadRequest(new TransactionCreateRequestDTO(OperationTypeEnum.EXPENSE, account, mercado, new BigDecimal("-1"), today, "x"));
        assertBadRequest(new TransactionCreateRequestDTO(OperationTypeEnum.EXPENSE, account, mercado, new BigDecimal("1.999"), today, "x"));
        assertBadRequest(new TransactionCreateRequestDTO(OperationTypeEnum.EXPENSE, account, mercado, null, today, "x"));
        assertBadRequest(new TransactionCreateRequestDTO(OperationTypeEnum.EXPENSE, account, mercado, BigDecimal.TEN, today.plusDays(5), "x"));
        assertBadRequest(new TransactionCreateRequestDTO(OperationTypeEnum.EXPENSE, account, mercado, BigDecimal.TEN, LocalDate.of(1999, 12, 31), "x"));
        assertBadRequest(new TransactionCreateRequestDTO(OperationTypeEnum.EXPENSE, account, mercado, BigDecimal.TEN, today, "x".repeat(256)));

        Assertions.assertEquals(0, new BigDecimal("100").compareTo(balance()));
    }

    private void assertBadRequest(TransactionCreateRequestDTO request){
        ResponseStatusException e = Assertions.assertThrows(ResponseStatusException.class,
                () -> transactionsService.createTransaction(request, owner));
        Assertions.assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
    }

    private BigDecimal balance(){
        return accountService.listAllAccounts(owner).getFirst().getAmount();
    }

    private Integer categoryId(String description){
        return categoryService.findByDescription(description, owner).orElseThrow().getCategoryId();
    }

    private Integer createOwner(String prefix){
        String email = prefix + "-" + UUID.randomUUID() + "@create.test";
        OwnerEntity owner = ownerRepository.save(new OwnerEntity(null, prefix, email, "x".repeat(60), null, OnboardingStepEnum.DONE, null, null, null));
        return owner.getOwnerId();
    }
}
