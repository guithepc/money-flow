package com.pctheone.money_flow.entities;

import com.pctheone.money_flow.enums.OperationTypeEnum;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;

//---- A learned answer, per direction (expense/income): lines whose merchant key is (or starts with) merchantKey go to categoryId.
//---- categoryId null = always skip (a transfer between the user's own accounts).
@Entity
@Table(name = "category_rule")
@Getter
@Setter
public class CategoryRuleEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "rule_id")
    private Integer ruleId;

    @Column(name = "owner_id", nullable = false)
    private Integer ownerId;

    @Column(name = "merchant_key", nullable = false)
    private String merchantKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation_type", nullable = false)
    private OperationTypeEnum operationType;

    @Column(name = "category_id")
    private Integer categoryId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
