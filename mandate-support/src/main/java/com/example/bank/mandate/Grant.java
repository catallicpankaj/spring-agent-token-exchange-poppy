package com.example.bank.mandate;

import java.math.BigDecimal;
import java.util.List;

/**
 * One entry of the {@code authorization_details} claim (RFC 9396).
 *
 * @param type what the entry is about, for example {@code payment}
 * @param actions what the agent may do, for example {@code read} or {@code send}
 * @param limit the most one transfer may move, or {@code null} when the entry allows no transfer
 */
public record Grant(String type, List<String> actions, Limit limit) {

    public record Limit(String currency, BigDecimal amount) {
    }
}
