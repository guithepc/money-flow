package com.pctheone.money_flow.controllers;

import com.pctheone.money_flow.dto.*;
import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.services.TransactionsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;


@RestController
@RequestMapping("/api/transactions")
public class TransactionsController {

    private static final Logger log = LoggerFactory.getLogger(TransactionsController.class);

    @Autowired
    TransactionsService transactionsService;

    private Integer getOwnerId() {
        return (Integer) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }

    @GetMapping("/total-spent-by-category")
    public ResponseEntity<TotalAmountDTO> totalSpentByCategory(@RequestParam LocalDate startDate, @RequestParam LocalDate endDate, @RequestParam Integer categoryId){
        Integer ownerId = getOwnerId();
        log.info("Total spent by category requested: startDate={}, endDate={}, categoryId={}, ownerId={}", startDate, endDate, categoryId, ownerId);
        BigDecimal result = transactionsService.totalSpentByCategoryAndTime(startDate, endDate, categoryId, ownerId);
        log.info("Total spent by category processed.");
        TotalAmountDTO totalDto = new TotalAmountDTO(result);

        return ResponseEntity.ok(totalDto);
    }

    @GetMapping("/total-recurring-by-time")
    public ResponseEntity<TotalAmountDTO> totalRecurringByTime(@RequestParam LocalDate startDate, @RequestParam LocalDate endDate, @RequestParam(required = false) Integer accountId, @RequestParam(required = false) CurrencyEnum currency){
        Integer ownerId = getOwnerId();
        log.info("Total recurring by time requested: startDate={}, endDate={}, accountId={}, currency={}, ownerId={}", startDate, endDate, accountId, currency, ownerId);
        BigDecimal result = transactionsService.totalRecurringByTime(startDate, endDate, accountId, currency, ownerId);
        log.info("Total recurring by time processed.");
        TotalAmountDTO totalDto = new TotalAmountDTO(result);

        return ResponseEntity.ok(totalDto);
    }

    @GetMapping("/total-income-by-time")
    public ResponseEntity<TotalAmountDTO> totalIncomeByTime(@RequestParam LocalDate startDate, @RequestParam LocalDate endDate, @RequestParam(required = false) Integer accountId, @RequestParam(required = false) CurrencyEnum currency){
        Integer ownerId = getOwnerId();
        log.info("Total income by time requested: startDate={}, endDate={}, accountId={}, currency={}, ownerId={}", startDate, endDate, accountId, currency, ownerId);
        BigDecimal result = transactionsService.totalIncomeByTime(startDate, endDate, accountId, currency, ownerId);
        log.info("Total income processed.");
        TotalAmountDTO totalDto = new TotalAmountDTO(result);

        return ResponseEntity.ok(totalDto);
    }

    @GetMapping("/total-spent-by-time")
    public ResponseEntity<TotalAmountDTO> totalSpentByTime(@RequestParam LocalDate startDate, @RequestParam LocalDate endDate, @RequestParam(required = false) Integer accountId, @RequestParam(required = false) CurrencyEnum currency){
        Integer ownerId = getOwnerId();
        log.info("Total Spent by time requested: startDate={}, endDate={}, accountId={}, currency={}, ownerId={}", startDate, endDate, accountId, currency, ownerId);
        BigDecimal result = transactionsService.totalSpentByTime(startDate, endDate, accountId, currency, ownerId);
        log.info("Total Spent processed.");
        TotalAmountDTO totalDto = new TotalAmountDTO(result);

        return ResponseEntity.ok(totalDto);
    }

    @GetMapping("/total-spent-ranked-by-category")
    public ResponseEntity<List<AmountAndCategoryDTO>> totalSpentByCategoryRanked(@RequestParam LocalDate startDate, @RequestParam LocalDate endDate, @RequestParam(required = false) Integer accountId, @RequestParam(required = false) CurrencyEnum currency){
        Integer ownerId = getOwnerId();
        log.info("Total spent ranked by category requested: startDate={}, endDate={}, accountId={}, currency={}, ownerId={}", startDate, endDate, accountId, currency, ownerId);
        List<AmountAndCategoryDTO> result = transactionsService.totalSpentInMonthByCategoryDesc(startDate, endDate, accountId, currency, ownerId);
        log.info("Total spent ranked by category processed - {} categories.", result.size());

        return ResponseEntity.ok(result);
    }

    //---- Manual entry (dashboard "+"): the service validates ownership, category type, amount and date.
    @PostMapping
    public ResponseEntity<TransactionDTO> createTransaction(@RequestBody TransactionCreateRequestDTO request){
        Integer ownerId = getOwnerId();
        log.info("Manual transaction requested: type={}, accountId={}, ownerId={}", request == null ? null : request.getOperationType(), request == null ? null : request.getAccountId(), ownerId);
        return ResponseEntity.status(HttpStatus.CREATED).body(transactionsService.createTransaction(request, ownerId));
    }

    @PutMapping("/{id}")
    public ResponseEntity<TransactionDTO> updateTransaction(@PathVariable Integer id, @RequestBody TransactionUpdateRequestDTO request){
        Integer ownerId = getOwnerId();
        log.info("Transaction update requested: id={}, ownerId={}", id, ownerId);
        return ResponseEntity.ok(transactionsService.updateTransaction(id, request, ownerId));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteTransaction(@PathVariable Integer id){
        Integer ownerId = getOwnerId();
        log.info("Transaction delete requested: id={}, ownerId={}", id, ownerId);
        //---- The service reverses the balance (an expense gives the money back, income takes it) and
        //---- throws FORBIDDEN when the transaction isn't the caller's. Empty means it doesn't exist.
        return transactionsService.deleteTransaction(id, ownerId)
                .map(deleted -> ResponseEntity.noContent().<Void>build())
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping
    public ResponseEntity<List<TransactionDTO>> listAllTransactions(@RequestParam LocalDate startDate, @RequestParam LocalDate endDate, @RequestParam(required = false) Integer accountId, @RequestParam(required = false) CurrencyEnum currency){
        Integer ownerId = getOwnerId();
        log.info("All transactions requested by ownerId={}", ownerId);
        List<TransactionDTO> result = transactionsService.listAllTransactions(startDate, endDate, accountId, currency, ownerId);
        log.info("All transactions list processed successfully");
        return ResponseEntity.ok(result);
    }

    @GetMapping("/income-expense-monthly")
    public ResponseEntity<List<MonthlyIncomeExpenseDTO>> monthlyIncomeExpense(@RequestParam LocalDate startDate, @RequestParam LocalDate endDate, @RequestParam(required = false) Integer accountId, @RequestParam(required = false) CurrencyEnum currency){
        Integer ownerId = getOwnerId();
        log.info("Monthly income expense requested: startDate={}, endDate={}, accountId={}, currency={}, ownerId={}", startDate, endDate, accountId, currency, ownerId);
        List<MonthlyIncomeExpenseDTO> result = transactionsService.monthlyIncomeExpense(startDate, endDate, accountId, currency, ownerId);
        log.info("Monthly income expense responded");
        return ResponseEntity.ok(result);
    }

    @GetMapping("/history-balance")
    public ResponseEntity<List<DailyBalanceDTO>> dailyBalance(@RequestParam LocalDate startDate, @RequestParam LocalDate endDate, @RequestParam(required = false) Integer accountId, @RequestParam(required = false) CurrencyEnum currency){
        Integer ownerId = getOwnerId();
        log.info("Daily balance requested: startDate={}, endDate={}, accountId={}, currency={}, ownerId={}", startDate, endDate, accountId, currency, ownerId);
        List<DailyBalanceDTO> result = transactionsService.dailyBalance(startDate, endDate, accountId, currency, ownerId);
        log.info("Daily balance responded.");
        return ResponseEntity.ok(result);
    }

}
