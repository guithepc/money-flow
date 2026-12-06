package com.pctheone.money_flow.entities;

import com.pctheone.money_flow.enums.MovementKindEnum;
import com.pctheone.money_flow.enums.OperationSourceEnum;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

//---- A Bitcoin buy (CONTRIBUTION) or sale (WITHDRAWAL), as the exchange receipt shows it.
@Entity
@Table(name = "investment_movement")
@Getter
@Setter
public class InvestmentMovementEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "movement_id")
    private Integer movementId;

    @Column(name = "position_id", nullable = false)
    private Integer positionId;

    @Column(name = "owner_id", nullable = false)
    private Integer ownerId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MovementKindEnum kind;

    //---- Day of executedAt in Brazil; kept for ordering and the CDI-era rows.
    @Column(name = "movement_date", nullable = false)
    private LocalDate movementDate;

    @Column(name = "executed_at", nullable = false)
    private Instant executedAt;

    //---- Money that moved, fee included: paid on a buy ("Total da transação"), received on a sale.
    @Column(nullable = false)
    private BigDecimal amount;

    @Column(nullable = false)
    private BigDecimal fee = BigDecimal.ZERO;

    @Column(name = "btc_quantity", nullable = false)
    private BigDecimal btcQuantity;

    //---- Price of 1 BTC in the position's currency, when the receipt or the owner gave it.
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OperationSourceEnum source = OperationSourceEnum.MANUAL;
}
