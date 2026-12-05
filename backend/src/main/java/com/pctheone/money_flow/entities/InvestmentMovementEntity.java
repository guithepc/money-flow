package com.pctheone.money_flow.entities;

import com.pctheone.money_flow.enums.MovementKindEnum;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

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

    @Column(name = "movement_date", nullable = false)
    private LocalDate movementDate;

    @Column(nullable = false)
    private BigDecimal amount;

    @Column(name = "btc_quantity")
    private BigDecimal btcQuantity;
}
