package com.pctheone.money_flow.entities;

import com.pctheone.money_flow.enums.AssetTypeEnum;
import com.pctheone.money_flow.enums.CurrencyEnum;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "investment_position")
@Getter
@Setter
public class InvestmentPositionEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "position_id")
    private Integer positionId;

    @Column(name = "owner_id", nullable = false)
    private Integer ownerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "asset_type", nullable = false)
    private AssetTypeEnum assetType;

    @Column(nullable = false)
    private String label;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(nullable = false, columnDefinition = "currency")
    private CurrencyEnum currency;

    @Column(name = "cdi_percent")
    private BigDecimal cdiPercent;

    @Column(name = "tax_exempt", nullable = false)
    private boolean taxExempt;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime createdAt;
}
