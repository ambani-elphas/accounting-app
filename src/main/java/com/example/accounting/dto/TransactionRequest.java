package com.example.accounting.dto;

import com.example.accounting.domain.TransactionType;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record TransactionRequest(
        @NotBlank(message = "{validation.description.required}") String description,
        @NotBlank(message = "{validation.category.required}") String category,
        @NotNull(message = "{validation.amount.required}")
        @DecimalMin(value = "0.01", message = "{validation.amount.positive}") BigDecimal amount,
        @NotNull(message = "{validation.type.required}") TransactionType type
) {
}
