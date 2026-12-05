package com.pctheone.money_flow.repositories;

import com.pctheone.money_flow.entities.StatementImportEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface StatementImportRepository extends JpaRepository<StatementImportEntity, Integer> {

    Optional<StatementImportEntity> findByImportIdAndOwnerId(Integer importId, Integer ownerId);

    //---- Row lock so a double tap on "confirm" can't import the same statement twice.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM StatementImportEntity i WHERE i.importId = :importId AND i.ownerId = :ownerId")
    Optional<StatementImportEntity> findForUpdate(@Param("importId") Integer importId, @Param("ownerId") Integer ownerId);

    //---- Abandoned reviews: their rows (bank descriptions) shouldn't linger. Rows go by ON DELETE CASCADE.
    @Modifying
    @Query(value = "DELETE FROM statement_import WHERE status = 'PENDING' AND created_at < :before", nativeQuery = true)
    int deletePendingCreatedBefore(@Param("before") LocalDateTime before);
}
