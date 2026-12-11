package com.example.accounting.service;

import com.example.accounting.domain.AuditAction;
import com.example.accounting.domain.AuditChain;
import com.example.accounting.domain.AuditEntryEntity;
import com.example.accounting.domain.AuditHeadEntity;
import com.example.accounting.domain.TransactionEntity;
import com.example.accounting.dto.AuditEntry;
import com.example.accounting.dto.AuditPage;
import com.example.accounting.dto.AuditVerification;
import com.example.accounting.repository.AuditEntryRepository;
import com.example.accounting.repository.AuditHeadRepository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Tamper-evident audit trail for transaction changes (roadmap #16, threat model T-02).
 *
 * <p>Each create, update and delete appends one entry inside the same database transaction as
 * the change, so a change cannot be saved without its audit entry. {@link #verify()} recomputes
 * every hash and reports the first entry that does not match.
 */
@Service
public class AuditLogService {

    private static final int MAX_PAGE_SIZE = 200;
    private static final int VERIFY_BATCH_SIZE = 500;

    private final AuditEntryRepository entries;
    private final AuditHeadRepository heads;
    private final ObjectMapper objectMapper;

    public AuditLogService(AuditEntryRepository entries, AuditHeadRepository heads, ObjectMapper objectMapper) {
        this.entries = entries;
        this.heads = heads;
        this.objectMapper = objectMapper;
    }

    /** Appends an entry. Must run inside the transaction that makes the change. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AuditAction action, TransactionEntity transaction) {
        AuditHeadEntity head = heads.lockHead()
                .orElseThrow(() -> new IllegalStateException("audit_head row is missing"));

        long seq = head.getLastSeq() + 1;
        String previousHash = head.getLastHash();
        String occurredAt = Instant.now().toString();
        String actor = currentActor();
        String transactionId = transaction.getId().toString();
        String details = snapshot(transaction);

        String hash = AuditChain.hash(seq, previousHash, occurredAt, actor, action.name(), transactionId, details);
        entries.save(new AuditEntryEntity(seq, occurredAt, actor, action.name(), transactionId, details, previousHash, hash));
        head.advanceTo(seq, hash);
    }

    @Transactional(readOnly = true)
    public AuditPage getPage(int page, int size) {
        var result = entries.findAll(PageRequest.of(page, Math.min(size, MAX_PAGE_SIZE), Sort.by(Sort.Direction.DESC, "seq")));
        return new AuditPage(
                result.getContent().stream().map(AuditEntry::from).toList(),
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages());
    }

    /**
     * Walks the chain from the first entry. Runs as a read-write transaction on purpose: that
     * routes it to the primary database, not a replica that may be behind.
     */
    @Transactional
    public AuditVerification verify() {
        AuditHeadEntity head = heads.findHead()
                .orElseThrow(() -> new IllegalStateException("audit_head row is missing"));

        long expectedSeq = 1;
        String expectedPreviousHash = AuditChain.GENESIS_HASH;
        long checked = 0;

        Slice<AuditEntryEntity> batch = entries.findBySeqGreaterThanOrderBySeqAsc(0, PageRequest.of(0, VERIFY_BATCH_SIZE));
        while (true) {
            for (AuditEntryEntity entry : batch.getContent()) {
                if (entry.getSeq() != expectedSeq) {
                    return AuditVerification.broken(checked, head, expectedSeq,
                            "Entry " + expectedSeq + " is missing: the next entry found is " + entry.getSeq() + ".");
                }
                if (!entry.getPreviousHash().equals(expectedPreviousHash)) {
                    return AuditVerification.broken(checked, head, entry.getSeq(),
                            "Entry " + entry.getSeq() + " does not link to the entry before it.");
                }
                if (!entry.computeHash().equals(entry.getHash())) {
                    return AuditVerification.broken(checked, head, entry.getSeq(),
                            "Entry " + entry.getSeq() + " was modified after it was written: its hash no longer matches its contents.");
                }
                checked++;
                expectedSeq++;
                expectedPreviousHash = entry.getHash();
            }
            if (!batch.hasNext()) {
                break;
            }
            batch = entries.findBySeqGreaterThanOrderBySeqAsc(expectedSeq - 1, PageRequest.of(0, VERIFY_BATCH_SIZE));
        }

        long lastSeq = expectedSeq - 1;
        if (lastSeq != head.getLastSeq() || !expectedPreviousHash.equals(head.getLastHash())) {
            String problem = lastSeq < head.getLastSeq()
                    ? "The chain ends at entry " + lastSeq + " but the head points at entry " + head.getLastSeq()
                            + ": entries were removed from the end."
                    : "The chain ends at entry " + lastSeq + " (hash " + expectedPreviousHash
                            + ") but the head records entry " + head.getLastSeq() + " (hash " + head.getLastHash() + ").";
            return AuditVerification.broken(checked, head, Math.min(lastSeq, head.getLastSeq()) + 1, problem);
        }
        return AuditVerification.intact(checked, head);
    }

    private String snapshot(TransactionEntity transaction) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("id", transaction.getId().toString());
        values.put("description", transaction.getDescription());
        values.put("category", transaction.getCategory());
        values.put("amount", transaction.getAmount().toPlainString());
        values.put("type", transaction.getType().name());
        values.put("createdAt", transaction.getCreatedAt().toString());
        try {
            return objectMapper.writeValueAsString(values);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize the audit snapshot", e);
        }
    }

    private static String currentActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null || !authentication.isAuthenticated() ? "system" : authentication.getName();
    }
}
