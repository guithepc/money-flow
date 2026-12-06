package com.pctheone.money_flow.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "market_rate")
@Getter
@Setter
@NoArgsConstructor
public class MarketRateEntity {
    @Id
    @Column(name = "rate_key")
    private String rateKey;

    @Column(nullable = false)
    private BigDecimal value;

    @Column(name = "priced_at", nullable = false)
    private Instant pricedAt;

    @Column(nullable = false)
    private String source;

    public MarketRateEntity(String rateKey, BigDecimal value, Instant pricedAt, String source) {
        this.rateKey = rateKey;
        this.value = value;
        this.pricedAt = pricedAt;
        this.source = source;
    }
}
