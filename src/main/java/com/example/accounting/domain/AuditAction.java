package com.example.accounting.domain;

/** What happened to a transaction. Part of every audit entry's hash. */
public enum AuditAction {
    CREATE,
    UPDATE,
    DELETE
}
