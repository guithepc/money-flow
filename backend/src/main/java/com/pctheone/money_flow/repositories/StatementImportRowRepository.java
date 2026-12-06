package com.pctheone.money_flow.repositories;

import com.pctheone.money_flow.entities.StatementImportRowEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface StatementImportRowRepository extends JpaRepository<StatementImportRowEntity, Integer> {

    List<StatementImportRowEntity> findByImportIdOrderByPositionAsc(Integer importId);

    List<StatementImportRowEntity> findByImportIdAndMerchantKey(Integer importId, String merchantKey);

    Optional<StatementImportRowEntity> findByRowIdAndImportId(Integer rowId, Integer importId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = "DELETE FROM statement_import_row WHERE import_id = :importId", nativeQuery = true)
    int deleteByImportId(@Param("importId") Integer importId);
}
