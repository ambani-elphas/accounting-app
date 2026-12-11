package com.example.accounting.dto;

import java.math.BigDecimal;

public record BalanceSummary(
        BigDecimal income,
        BigDecimal expenses,
        BigDecimal balance
) {
}
