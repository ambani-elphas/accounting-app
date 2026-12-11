package com.example.accounting.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * One link in the audit hash chain. Rows are only ever inserted.
 *
 * <p>Every field that goes into the hash is stored as text, exactly as it was hashed, so the
 * database cannot round a timestamp or an amount and break verification by accident.
 */
@Entity
@Table(name = "audit_log")
public class AuditEntryEntity {

    @Id
    @Column(name = "seq")
    private long seq;

    @Column(name = "occurred_at", nullable = false, length = 40)
    private String occurredAt;

    @Column(name = "actor", nullable = false, length = 100)
    private String actor;

    @Column(name = "action", nullable = false, length = 10)
    private String action;

    @Column(name = "transaction_id", nullable = false, length = 36)
    private String transactionId;

    @Column(name = "details", nullable = false, length = 4000)
    private String details;

    @Column(name = "previous_hash", nullable = false, length = 64)
    private String previousHash;

    @Column(name = "hash", nullable = false, length = 64, unique = true)
    private String hash;

    protected AuditEntryEntity() {
    }

    public AuditEntryEntity(long seq, String occurredAt, String actor, String action, String transactionId,
                     String details, String previousHash, String hash) {
        this.seq = seq;
        this.occurredAt = occurredAt;
        this.actor = actor;
        this.action = action;
        this.transactionId = transactionId;
        this.details = details;
        this.previousHash = previousHash;
        this.hash = hash;
    }

    public long getSeq() {
        return seq;
    }

    public String getOccurredAt() {
        return occurredAt;
    }

    public String getActor() {
        return actor;
    }

    public String getAction() {
        return action;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public String getDetails() {
        return details;
    }

    public String getPreviousHash() {
        return previousHash;
    }

    public String getHash() {
        return hash;
    }

    /** The hash this entry should have, recomputed from its stored fields. */
    public String computeHash() {
        return AuditChain.hash(seq, previousHash, occurredAt, actor, action, transactionId, details);
    }
}
