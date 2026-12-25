package com.example.bank.transactions;

import java.math.BigDecimal;

public record Transaction(String id, String counterparty, BigDecimal amount, String memo) {
}
