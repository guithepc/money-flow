package com.pctheone.money_flow.entities;

import com.pctheone.money_flow.enums.OperationTypeEnum;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

//---- One statement line under review. action IMPORT with no category = still a question for the user.
@Entity
@Table(name = "statement_import_row")
@Getter
@Setter
public class StatementImportRowEntity {

    public enum Action { IMPORT, SKIP }

    public enum SkipReason { DUPLICATE, TRANSFER, USER }

    //---- Where the category came from. USER counts as answered by the user; the rest as automatic.
    public enum CategorySource { RULE, HISTORY, LLM, USER }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "row_id")
    private Integer rowId;

    @Column(name = "import_id", nullable = false)
    private Integer importId;

    @Column(nullable = false)
    private int position;

    @Column(name = "booked_on", nullable = false)
    private LocalDate bookedOn;

    @Column(nullable = false)
    private String description;

    @Column(name = "merchant_key", nullable = false)
    private String merchantKey;

    @Column(nullable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation_type", nullable = false)
    private OperationTypeEnum operationType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Action action;

    @Enumerated(EnumType.STRING)
    @Column(name = "skip_reason")
    private SkipReason skipReason;

    @Column(name = "category_id")
    private Integer categoryId;

    @Enumerated(EnumType.STRING)
    @Column(name = "category_source")
    private CategorySource categorySource;

    @Column(name = "suggested_category_id")
    private Integer suggestedCategoryId;

    @Column(name = "duplicate_of")
    private Integer duplicateOf;

    public boolean needsAnswer() {
        return action == Action.IMPORT && categoryId == null;
    }
}
