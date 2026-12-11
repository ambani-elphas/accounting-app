package com.example.accounting.dto;

import com.example.accounting.domain.AuditEntryEntity;

import com.fasterxml.jackson.annotation.JsonRawValue;

/** One audit entry as the API returns it. {@code details} is the transaction as it was then. */
public record AuditEntry(
        long seq,
        String occurredAt,
        String actor,
        String action,
        String transactionId,
        @JsonRawValue String details,
        String previousHash,
        String hash
) {
    public static AuditEntry from(AuditEntryEntity entity) {
        return new AuditEntry(entity.getSeq(), entity.getOccurredAt(), entity.getActor(), entity.getAction(),
                entity.getTransactionId(), entity.getDetails(), entity.getPreviousHash(), entity.getHash());
    }
}
