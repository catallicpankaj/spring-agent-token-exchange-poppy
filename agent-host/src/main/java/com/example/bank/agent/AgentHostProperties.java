package com.example.bank.agent;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param domain the bank's domain, with the port when it is not 443 (Poppy 1.0 section 3.1)
 * @param publicUrl where agents reach this service. It is also the audience of Poppy tokens.
 * @param maxToolCalls the most tool calls the model may ask for in one turn
 */
@ConfigurationProperties("bank")
public record AgentHostProperties(String issuer, String domain, String publicUrl, String transactionsUrl,
        String paymentsUrl, int maxToolCalls, Client client, Behavior behavior) {

    /** This service's own OAuth client at the auth server. */
    public record Client(String id, String secret) {
    }

    public record Behavior(boolean enabled, int maxListCalls, Duration window, Duration sessionTtl) {
    }
}
