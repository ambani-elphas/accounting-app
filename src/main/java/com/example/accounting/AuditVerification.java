package com.example.accounting;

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
    static AuditVerification intact(long checked, AuditHeadEntity head) {
        return new AuditVerification(true, checked, head.getLastSeq(), head.getLastHash(), null, null);
    }

    static AuditVerification broken(long checked, AuditHeadEntity head, long firstInvalidSeq, String problem) {
        return new AuditVerification(false, checked, head.getLastSeq(), head.getLastHash(), firstInvalidSeq, problem);
    }
}
