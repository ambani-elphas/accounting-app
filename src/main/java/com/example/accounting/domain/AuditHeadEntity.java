package com.example.accounting.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * The single row that points at the newest audit entry.
 *
 * <p>Appends lock this row, so entries get gap-free sequence numbers even with several app
 * instances. Verification compares the end of the chain with it, which catches entries
 * deleted from the end. Publishing {@link #getLastHash()} somewhere else (a ticket, a signed
 * log) also catches someone rewriting the chain and this row together.
 */
@Entity
@Table(name = "audit_head")
public class AuditHeadEntity {

    public static final int ID = 1;

    @Id
    private int id = ID;

    @Column(name = "last_seq", nullable = false)
    private long lastSeq;

    @Column(name = "last_hash", nullable = false, length = 64)
    private String lastHash = AuditChain.GENESIS_HASH;

    protected AuditHeadEntity() {
    }

    public static AuditHeadEntity empty() {
        return new AuditHeadEntity();
    }

    public long getLastSeq() {
        return lastSeq;
    }

    public String getLastHash() {
        return lastHash;
    }

    public void advanceTo(long seq, String hash) {
        this.lastSeq = seq;
        this.lastHash = hash;
    }
}
