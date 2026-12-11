package com.example.accounting.repository;

import com.example.accounting.domain.AuditHeadEntity;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.Optional;

public interface AuditHeadRepository extends Repository<AuditHeadEntity, Integer> {

    AuditHeadEntity save(AuditHeadEntity head);

    boolean existsById(Integer id);

    /** SELECT ... FOR UPDATE on the single head row: one append at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select h from AuditHeadEntity h where h.id = " + AuditHeadEntity.ID)
    Optional<AuditHeadEntity> lockHead();

    @Query("select h from AuditHeadEntity h where h.id = " + AuditHeadEntity.ID)
    Optional<AuditHeadEntity> findHead();
}
