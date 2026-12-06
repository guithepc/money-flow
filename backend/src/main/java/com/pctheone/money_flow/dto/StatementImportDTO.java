package com.pctheone.money_flow.dto;

import com.pctheone.money_flow.enums.CurrencyEnum;
import com.pctheone.money_flow.enums.OperationTypeEnum;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

//---- What the PWA (and later the voice agent) shows while reviewing an import: summary, grouped questions and rows.
public record StatementImportDTO(
        Integer importId,
        Integer accountId,
        String accountName,
        CurrencyEnum currency,
        String format,
        String status,
        String reconciliation,
        BigDecimal openingBalance,
        BigDecimal closingBalance,
        //---- Whether confirm may set the account balance from closingBalance (trusted source, no mismatch).
        boolean canAlignBalance,
        LocalDate periodStart,
        LocalDate periodEnd,
        Summary summary,
        List<Question> questions,
        List<Row> rows) {

    //---- "Importei 84 transações: 71 categorizadas, 13 precisam de você".
    public record Summary(int total, int toImport, int categorized, int needsAnswer, int duplicates, int transfers, int ignored, int skippedOtherCurrency) {}

    //---- One question per merchant: "MB WAY TRF JOAO S — 3 vezes, 45 €". suggestions: most likely categories first.
    public record Question(String merchantKey, String description, OperationTypeEnum operationType, int count, BigDecimal total, List<Integer> suggestions) {}

    public record Row(Integer rowId, LocalDate date, String description, String merchantKey, BigDecimal amount, OperationTypeEnum operationType,
                      String action, String skipReason, Integer categoryId, String categorySource, Integer suggestedCategoryId, Integer duplicateOf) {}

    public record ConfirmResult(int imported, int autoCategorized, int userCategorized, int corrected, BigDecimal newBalance, CurrencyEnum currency) {}
}
