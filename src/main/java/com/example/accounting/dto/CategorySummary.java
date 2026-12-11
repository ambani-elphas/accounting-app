package com.example.accounting.dto;

import java.math.BigDecimal;

public record CategorySummary(
        String category,
        BigDecimal income,
        BigDecimal expenses,
        BigDecimal balance
) {
}
