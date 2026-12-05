package com.pctheone.money_flow.repositories;

import com.pctheone.money_flow.entities.CategoryRuleEntity;
import com.pctheone.money_flow.enums.OperationTypeEnum;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CategoryRuleRepository extends JpaRepository<CategoryRuleEntity, Integer> {

    List<CategoryRuleEntity> findByOwnerId(Integer ownerId);

    Optional<CategoryRuleEntity> findByOwnerIdAndMerchantKeyAndOperationType(Integer ownerId, String merchantKey, OperationTypeEnum operationType);
}
