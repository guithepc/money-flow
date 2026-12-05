package com.pctheone.money_flow.repositories;

import com.pctheone.money_flow.entities.InvestmentMovementEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;

import java.util.List;
import java.util.Optional;

public interface InvestmentMovementRepository extends JpaRepository<InvestmentMovementEntity, Integer> {

    List<InvestmentMovementEntity> findByPositionIdAndOwnerIdOrderByMovementDateAscMovementIdAsc(Integer positionId, Integer ownerId);

    List<InvestmentMovementEntity> findByOwnerIdOrderByMovementDateAscMovementIdAsc(Integer ownerId);

    //---- Oldest movement of any CDI position: how far back the stored CDI must go.
    @Query("SELECT MIN(m.movementDate) FROM InvestmentMovementEntity m, InvestmentPositionEntity p "
            + "WHERE m.positionId = p.positionId AND p.assetType = com.pctheone.money_flow.enums.AssetTypeEnum.CDI")
    Optional<LocalDate> oldestCdiMovementDate();

    Optional<InvestmentMovementEntity> findByMovementIdAndOwnerId(Integer movementId, Integer ownerId);
}
