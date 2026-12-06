package com.pctheone.money_flow.repositories;

import com.pctheone.money_flow.entities.MarketRateEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MarketRateRepository extends JpaRepository<MarketRateEntity, String> {
}
