package com.example.bank.auth;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationGrantAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenExchangeAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.stereotype.Component;

/** Sets the audience of each token, and the mandate of the tokens that come out of the exchange. */
@Component
class TokenClaims implements OAuth2TokenCustomizer<JwtEncodingContext> {

    private final BankAuthProperties bank;

    TokenClaims(BankAuthProperties bank) {
        this.bank = bank;
    }

    @Override
    public void customize(JwtEncodingContext context) {
        AuthorizationGrantType grantType = context.getAuthorizationGrantType();
        if (AuthorizationGrantType.TOKEN_EXCHANGE.equals(grantType)) {
            internalToken(context);
        }
        else if (AuthorizationGrantType.CLIENT_CREDENTIALS.equals(grantType)) {
            // The agent host's own token is only good for the exchange, so its audience is this server.
            // The legacy client's token has the broad audience that makes the first trap work.
            boolean legacy = context.getRegisteredClient().getClientId().equals(Clients.LEGACY_AGENT_HOST);
            context.getClaims().audience(List.of(legacy ? "internal-services" : bank.issuer()));
        }
        else {
            poppyToken(context);
        }
    }

    /** Poppy 1.0 section 4.5: without a resource parameter (RFC 8707) the token is the default token. */
    private void poppyToken(JwtEncodingContext context) {
        OAuth2AuthorizationGrantAuthenticationToken grant = context.getAuthorizationGrant();
        Object resource = grant.getAdditionalParameters().get("resource");
        if (resource != null && !resource.equals(bank.frontDoor())) {
            throw new OAuth2AuthenticationException(
                    new OAuth2Error("invalid_target", "Unknown resource", null));
        }
        context.getClaims()
                .audience(List.of(bank.frontDoor()))
                .claim("client_id", context.getRegisteredClient().getClientId());
    }

    private void internalToken(JwtEncodingContext context) {
        OAuth2TokenExchangeAuthenticationToken grant = context.getAuthorizationGrant();
        String audience = grant.getAudiences().iterator().next();
        Map<String, Object> subjectClaims = context.getAuthorization().getToken(grant.getSubjectToken()).getClaims();

        context.getClaims().claims(claims -> {
            claims.put("aud", List.of(audience));
            claims.put("authorization_details", authorizationDetails(audience, context.getAuthorizedScopes()));

            // Spring fills act.iss and act.sub from the actor token. We nest the customer's own agent
            // under it, so the token names the whole chain: customer, her agent, our agent host.
            Map<String, Object> act = new LinkedHashMap<>((Map<String, Object>) claims.get("act"));
            act.put("act", Map.of("sub", subjectClaims.get("client_id")));
            claims.put("act", act);

            // An internal token must not outlive the Poppy token it came from.
            Instant subjectExpiry = (Instant) subjectClaims.get("exp");
            if (subjectExpiry.isBefore((Instant) claims.get("exp"))) {
                claims.put("exp", subjectExpiry);
            }
        });
    }

    /** RFC 9396. The server derives this from approved scopes. The agent host cannot ask for more. */
    private List<Map<String, Object>> authorizationDetails(String audience, Set<String> scopes) {
        if (audience.equals("transactions-service")) {
            return List.of(Map.of("type", "account_information", "actions", List.of("read")));
        }
        Map<String, Object> payment = new LinkedHashMap<>();
        payment.put("type", "payment");
        List<String> actions = new ArrayList<>();
        if (scopes.contains(Clients.READ_SCOPE)) {
            actions.add("read");
        }
        if (scopes.contains(Clients.SEND_SCOPE)) {
            actions.add("send");
            payment.put("limit", Map.of("currency", "USD", "amount", bank.transferLimit().toPlainString()));
        }
        payment.put("actions", actions);
        return List.of(payment);
    }
}
