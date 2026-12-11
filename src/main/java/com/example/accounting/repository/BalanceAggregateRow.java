package com.example.accounting.repository;

import java.math.BigDecimal;

public interface BalanceAggregateRow {
    BigDecimal getIncome();

    BigDecimal getExpenses();
}
