package com.pctheone.money_flow.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "cdi_daily_rate")
@Getter
@Setter
@NoArgsConstructor
public class CdiDailyRateEntity {
    @Id
    @Column(name = "rate_date")
    private LocalDate rateDate;

    //---- % per business day, as SGS series 12 publishes it (0.055131 = 0.055131% that day).
    @Column(name = "rate_percent", nullable = false)
    private BigDecimal ratePercent;

    public CdiDailyRateEntity(LocalDate rateDate, BigDecimal ratePercent) {
        this.rateDate = rateDate;
        this.ratePercent = ratePercent;
    }
}
