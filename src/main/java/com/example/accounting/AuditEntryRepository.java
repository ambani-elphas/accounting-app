package com.example.accounting;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.repository.Repository;

/** Append-only on purpose: there is no update or delete method. */
interface AuditEntryRepository extends Repository<AuditEntryEntity, Long> {

    AuditEntryEntity save(AuditEntryEntity entry);

    Page<AuditEntryEntity> findAll(Pageable pageable);

    /** Keyset paging for verification, so memory use does not grow with the log. */
    Slice<AuditEntryEntity> findBySeqGreaterThanOrderBySeqAsc(long seq, Pageable pageable);
}
