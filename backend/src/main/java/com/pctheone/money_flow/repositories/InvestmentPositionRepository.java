package com.pctheone.money_flow.repositories;

import com.pctheone.money_flow.entities.InvestmentPositionEntity;
import com.pctheone.money_flow.enums.CurrencyEnum;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InvestmentPositionRepository extends JpaRepository<InvestmentPositionEntity, Integer> {

    List<InvestmentPositionEntity> findByOwnerIdOrderByPositionIdAsc(Integer ownerId);

    Optional<InvestmentPositionEntity> findByPositionIdAndOwnerId(Integer positionId, Integer ownerId);

    Optional<InvestmentPositionEntity> findByOwnerIdAndCurrency(Integer ownerId, CurrencyEnum currency);
}
