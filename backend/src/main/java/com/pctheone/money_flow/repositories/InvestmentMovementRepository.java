package com.pctheone.money_flow.repositories;

import com.pctheone.money_flow.entities.InvestmentMovementEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InvestmentMovementRepository extends JpaRepository<InvestmentMovementEntity, Integer> {

    List<InvestmentMovementEntity> findByPositionIdAndOwnerIdOrderByExecutedAtAscMovementIdAsc(Integer positionId, Integer ownerId);

    List<InvestmentMovementEntity> findByOwnerIdOrderByExecutedAtAscMovementIdAsc(Integer ownerId);

    Optional<InvestmentMovementEntity> findByMovementIdAndOwnerId(Integer movementId, Integer ownerId);
}
