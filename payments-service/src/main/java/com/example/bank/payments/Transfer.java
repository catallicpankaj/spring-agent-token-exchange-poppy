package com.example.bank.payments;

import java.math.BigDecimal;

public record Transfer(String id, String customer, String recipient, BigDecimal amount, String note) {

    public record Request(String recipient, BigDecimal amount, String note) {
    }
}
