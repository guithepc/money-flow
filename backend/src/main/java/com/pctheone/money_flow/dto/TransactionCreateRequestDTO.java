package com.pctheone.money_flow.dto;

import com.pctheone.money_flow.enums.OperationTypeEnum;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

//---- Manual entry from the dashboard's "+" button (no AI). Currency comes from the account.
@Getter
@AllArgsConstructor
@NoArgsConstructor
public class TransactionCreateRequestDTO {
    private OperationTypeEnum operationType;
    private Integer accountId;
    private Integer categoryId;
    private BigDecimal amount;
    private LocalDate date;
    //---- Optional: blank falls back to the category name, so the list never shows an empty row.
    private String description;
}
