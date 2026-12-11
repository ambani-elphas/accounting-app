package com.example.accounting.dto;

import com.example.accounting.domain.TransactionType;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record Transaction(
        UUID id,
        String description,
        String category,
        BigDecimal amount,
        TransactionType type,
        Instant createdAt
) {
}
