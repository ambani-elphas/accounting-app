package com.example.accounting.repository;

import java.math.BigDecimal;

public interface CategoryAggregateRow {
    String getCategory();

    BigDecimal getIncome();

    BigDecimal getExpenses();
}
