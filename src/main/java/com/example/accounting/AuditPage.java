package com.example.accounting;

import java.util.List;

public record AuditPage(List<AuditEntry> items, int page, int size, long totalItems, int totalPages) {
}
