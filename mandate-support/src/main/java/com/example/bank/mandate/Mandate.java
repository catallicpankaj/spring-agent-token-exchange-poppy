package com.example.bank.mandate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.springframework.security.oauth2.jwt.Jwt;

/**
 * What a customer allowed an agent to do, read from an internal token.
 *
 * @param customer the {@code sub} claim: whose account this is
 * @param actor the {@code act.sub} claim: the bank service acting right now
 * @param personalAgent the nested {@code act.act.sub} claim: the customer's own agent.
 * RFC 8693 section 4.1 says nested actors are informational, so this is for the audit log
 * and never for an access decision.
 * @param grants the {@code authorization_details} claim
 */
public record Mandate(String customer, String actor, String personalAgent, List<Grant> grants) {

    public static final String READ = "read";
    public static final String SEND = "send";
    public static final String PAYMENT = "payment";
    public static final String ACCOUNT_INFORMATION = "account_information";

    public Mandate {
        grants = List.copyOf(grants);
    }

    /** Reads the mandate. A claim that is missing or has the wrong shape grants nothing. */
    public static Mandate from(Jwt jwt) {
        List<Grant> grants = jwt.getClaim("authorization_details") instanceof List<?> details
                ? details.stream().flatMap(Mandate::toGrant).toList()
                : List.of();
        return new Mandate(jwt.getSubject(), actorOf(jwt), personalAgentOf(jwt), grants);
    }

    static String actorOf(Jwt jwt) {
        return jwt.getClaim("act") instanceof Map<?, ?> act && act.get("sub") instanceof String sub ? sub : null;
    }

    static String personalAgentOf(Jwt jwt) {
        return jwt.getClaim("act") instanceof Map<?, ?> act && act.get("act") instanceof Map<?, ?> nested
                && nested.get("sub") instanceof String sub ? sub : null;
    }

    public boolean allows(String type, String action) {
        return grants.stream().anyMatch(grant -> grant.type().equals(type) && grant.actions().contains(action));
    }

    /** True only when a payment grant has the send action and a limit in this currency that covers the amount. */
    public boolean allowsTransfer(BigDecimal amount, String currency) {
        return amount != null && amount.signum() > 0 && grants.stream()
                .filter(grant -> grant.type().equals(PAYMENT) && grant.actions().contains(SEND))
                .map(Grant::limit)
                .anyMatch(limit -> limit != null && limit.currency().equals(currency)
                        && amount.compareTo(limit.amount()) <= 0);
    }

    private static Stream<Grant> toGrant(Object detail) {
        if (!(detail instanceof Map<?, ?> map) || !(map.get("type") instanceof String type)
                || !(map.get("actions") instanceof List<?> actions)) {
            return Stream.empty();
        }
        return Stream.of(new Grant(type, actions.stream().map(String::valueOf).toList(), toLimit(map.get("limit"))));
    }

    private static Grant.Limit toLimit(Object limit) {
        if (limit instanceof Map<?, ?> map && map.get("currency") instanceof String currency
                && map.get("amount") instanceof String amount) {
            try {
                return new Grant.Limit(currency, new BigDecimal(amount));
            }
            catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }
}
