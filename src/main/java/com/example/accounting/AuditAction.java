package com.example.accounting;

/** What happened to a transaction. Part of every audit entry's hash. */
public enum AuditAction {
    CREATE,
    UPDATE,
    DELETE
}
