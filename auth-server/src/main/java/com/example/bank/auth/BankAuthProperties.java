package com.example.bank.auth;

import java.math.BigDecimal;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param issuer this server's OAuth issuer identifier
 * @param frontDoor the bank's front door, {@code https://{organization.domain}} in the Poppy spec.
 * It is the audience of the default Poppy access token.
 * @param internalTokenTtl how long a token from the exchange lives, 5 minutes at most
 * @param transferLimit the most one transfer may move. This is bank policy: a Poppy scope has no amount.
 */
@ConfigurationProperties("bank")
public record BankAuthProperties(String issuer, String frontDoor, Duration internalTokenTtl, BigDecimal transferLimit,
        PersonalAgent personalAgent, String agentHostSecret, String legacyAgentHostSecret) {

    public BankAuthProperties {
        if (internalTokenTtl.compareTo(Duration.ofMinutes(5)) > 0) {
            throw new IllegalArgumentException("bank.internal-token-ttl must be 5 minutes or less");
        }
    }

    /** The one personal agent this demo knows. A real server would read the client metadata document. */
    public record PersonalAgent(String clientId, String jwksUri, String redirectUri) {
    }
}
