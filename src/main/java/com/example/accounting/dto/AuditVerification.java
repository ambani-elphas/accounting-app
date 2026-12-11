package com.example.accounting.dto;

import com.example.accounting.domain.AuditHeadEntity;

/**
 * Result of walking the audit chain. {@code headHash} is worth recording outside the app: if a
 * later verification ends at a different hash for the same {@code headSeq}, the log was rewritten.
 */
public record AuditVerification(
        boolean valid,
        long entriesChecked,
        long headSeq,
        String headHash,
        Long firstInvalidSeq,
        String problem
) {
    public static AuditVerification intact(long checked, AuditHeadEntity head) {
        return new AuditVerification(true, checked, head.getLastSeq(), head.getLastHash(), null, null);
    }

    public static AuditVerification broken(long checked, AuditHeadEntity head, long firstInvalidSeq, String problem) {
        return new AuditVerification(false, checked, head.getLastSeq(), head.getLastHash(), firstInvalidSeq, problem);
    }
}
