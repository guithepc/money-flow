package com.pctheone.money_flow.entities;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

//---- One uploaded bank statement (PCT-118). Rows live in statement_import_row while PENDING; afterwards only the
//---- counters stay. Foreign keys are plain ids: the import never needs the owner or account graph loaded.
@Entity
@Table(name = "statement_import")
@Getter
@Setter
public class StatementImportEntity {

    public enum Status { PENDING, CONFIRMED, DISCARDED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "import_id")
    private Integer importId;

    @Column(name = "owner_id", nullable = false)
    private Integer ownerId;

    @Column(name = "account_id", nullable = false)
    private Integer accountId;

    @Column(nullable = false)
    private String format;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status = Status.PENDING;

    @Column(nullable = false)
    private String reconciliation;

    @Column(name = "opening_balance")
    private BigDecimal openingBalance;

    @Column(name = "closing_balance")
    private BigDecimal closingBalance;

    @Column(name = "period_start")
    private LocalDate periodStart;

    @Column(name = "period_end")
    private LocalDate periodEnd;

    @Column(name = "total_rows", nullable = false)
    private int totalRows;

    @Column(name = "skipped_other_currency", nullable = false)
    private int skippedOtherCurrency;

    @Column(name = "imported_rows", nullable = false)
    private int importedRows;

    @Column(name = "auto_categorized", nullable = false)
    private int autoCategorized;

    @Column(name = "user_categorized", nullable = false)
    private int userCategorized;

    @Column(nullable = false)
    private int corrected;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;
}
