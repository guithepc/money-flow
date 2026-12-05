package com.pctheone.money_flow.repositories;

import com.pctheone.money_flow.entities.CdiDailyRateEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface CdiDailyRateRepository extends JpaRepository<CdiDailyRateEntity, LocalDate> {

    List<CdiDailyRateEntity> findByRateDateGreaterThanEqualAndRateDateLessThanOrderByRateDateAsc(LocalDate from, LocalDate toExclusive);

    Optional<CdiDailyRateEntity> findTopByOrderByRateDateDesc();

    Optional<CdiDailyRateEntity> findTopByOrderByRateDateAsc();
}
