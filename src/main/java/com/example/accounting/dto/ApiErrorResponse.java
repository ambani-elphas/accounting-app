package com.example.accounting.dto;

import java.util.List;

public record ApiErrorResponse(
        String message,
        List<String> errors
) {
}
