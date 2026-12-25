package com.example.bank.mandate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.security.oauth2.jwt.Jwt;

import static org.assertj.core.api.Assertions.assertThat;

class MandateTest {

    private static final Map<String, Object> LIMIT = Map.of("currency", "USD", "amount", "500.00");

    @Test
    void readOnlyGrantAllowsNoTransfer() {
        Mandate mandate = Mandate.from(token(Map.of("type", "payment", "actions", List.of("read"))).build());
        assertThat(mandate.allows("payment", "read")).isTrue();
        assertThat(mandate.allows("payment", "send")).isFalse();
        assertThat(mandate.allowsTransfer(new BigDecimal("0.01"), "USD")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.01", "480", "500.00", "500"})
    void amountsUpToTheLimitAreAllowed(String amount) {
        assertThat(sendMandate().allowsTransfer(new BigDecimal(amount), "USD")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"500.01", "0", "-1"})
    void otherAmountsAreNot(String amount) {
        assertThat(sendMandate().allowsTransfer(new BigDecimal(amount), "USD")).isFalse();
    }

    @Test
    void otherCurrenciesAndMissingAmountsAreNot() {
        assertThat(sendMandate().allowsTransfer(BigDecimal.ONE, "EUR")).isFalse();
        assertThat(sendMandate().allowsTransfer(null, "USD")).isFalse();
    }

    @Test
    void missingOrBrokenDetailsGrantNothing() {
        assertThat(Mandate.from(token().build()).grants()).isEmpty();
        assertThat(Mandate.from(token().claim("authorization_details", "payment").build()).grants()).isEmpty();
        // A send action without a usable limit is not a blank cheque.
        assertThat(Mandate.from(token(Map.of("type", "payment", "actions", List.of("send"))).build())
                .allowsTransfer(BigDecimal.ONE, "USD")).isFalse();
        assertThat(Mandate.from(token(Map.of("type", "payment", "actions", List.of("send"),
                "limit", Map.of("currency", "USD", "amount", "lots"))).build())
                .allowsTransfer(BigDecimal.ONE, "USD")).isFalse();
    }

    @Test
    void validatorChecksIssuerAudienceExpiryAndActor() {
        assertThat(valid(token().build())).isTrue();
        assertThat(valid(token().issuer("https://evil.example").build())).isFalse();
        assertThat(valid(token().audience(List.of("transactions-service")).build())).isFalse();
        assertThat(valid(token().expiresAt(Instant.now().minusSeconds(120)).issuedAt(Instant.now().minusSeconds(300))
                .build())).isFalse();
        assertThat(valid(token().claims(claims -> claims.remove("exp")).build())).isFalse();
        assertThat(valid(token().claims(claims -> claims.remove("act")).build())).isFalse();
        assertThat(valid(token().claim("act", Map.of("sub", "some-other-service",
                "act", Map.of("sub", "https://agent.example/agent.json"))).build())).isFalse();
        // A nested actor is informational (RFC 8693 section 4.1), so a missing one changes nothing.
        assertThat(valid(token().claim("act", Map.of("sub", "agent-host")).build())).isTrue();
    }

    private static boolean valid(Jwt jwt) {
        return !InternalTokenDecoders.validator("https://auth.example", "payments-service", Set.of("agent-host"))
                .validate(jwt).hasErrors();
    }

    private static Mandate sendMandate() {
        return Mandate.from(token(Map.of("type", "payment", "actions", List.of("read", "send"), "limit", LIMIT)).build());
    }

    @SafeVarargs
    private static Jwt.Builder token(Map<String, Object>... details) {
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "RS256")
                .issuer("https://auth.example")
                .audience(List.of("payments-service"))
                .subject("maya")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .claim("act", Map.of("sub", "agent-host", "act", Map.of("sub", "https://agent.example/agent.json")));
        return details.length == 0 ? builder : builder.claim("authorization_details", Arrays.asList(details));
    }
}
