package com.example.bank.auth;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2Token;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenExchangeAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenExchangeAuthenticationToken;

/**
 * Adds the checks that keep an exchanged token inside what the customer approved, then hands over
 * to Spring's own provider.
 *
 * <p>Spring Security 7.2.1 checks the requested scopes against the scopes the <em>client</em> is
 * registered for. It does not compare them with the scopes of the <em>subject token</em>. The agent
 * host is registered for {@code payments:send}, because some customers approve payments. Without
 * this class it could swap a read-only token for one that sends money.
 */
class MandateTokenExchangeProvider implements AuthenticationProvider {

    /** Which scopes make sense at which service. */
    static final Map<String, Set<String>> SCOPES_BY_AUDIENCE = Map.of(
            "transactions-service", Set.of(Clients.READ_SCOPE),
            "payments-service", Set.of(Clients.READ_SCOPE, Clients.SEND_SCOPE));

    private final OAuth2TokenExchangeAuthenticationProvider delegate;
    private final OAuth2AuthorizationService authorizations;
    private final String frontDoor;

    MandateTokenExchangeProvider(OAuth2TokenExchangeAuthenticationProvider delegate,
            OAuth2AuthorizationService authorizations, String frontDoor) {
        this.delegate = delegate;
        this.authorizations = authorizations;
        this.frontDoor = frontDoor;
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        var request = (OAuth2TokenExchangeAuthenticationToken) authentication;

        if (request.getAudiences().size() != 1 || !request.getResources().isEmpty()
                || !SCOPES_BY_AUDIENCE.containsKey(request.getAudiences().iterator().next())) {
            throw error("invalid_target", "Name exactly one known service in audience");
        }
        String audience = request.getAudiences().iterator().next();

        // The subject token must be a customer's token for the front door. This stops a client from
        // exchanging an actor token, or a token that came out of an earlier exchange.
        Map<String, Object> subjectClaims = claimsOf(request.getSubjectToken());
        if (subjectClaims == null || !(subjectClaims.get("aud") instanceof Iterable<?> aud)
                || !contains(aud, frontDoor)) {
            throw error(OAuth2ErrorCodes.INVALID_GRANT, "The subject token was not issued for the front door");
        }

        // The actor token must belong to the client that is calling. Otherwise one service could
        // put another service's name in the act claim.
        var client = (OAuth2ClientAuthenticationToken) request.getPrincipal();
        Map<String, Object> actorClaims = request.getActorToken() == null ? null : claimsOf(request.getActorToken());
        if (actorClaims == null || !client.getRegisteredClient().getClientId().equals(actorClaims.get("sub"))) {
            throw error(OAuth2ErrorCodes.INVALID_REQUEST, "Send your own access token as actor_token");
        }

        Set<String> approved = new LinkedHashSet<>();
        if (subjectClaims.get("scope") instanceof Iterable<?> scopes) {
            scopes.forEach(scope -> approved.add(scope.toString()));
        }
        approved.retainAll(SCOPES_BY_AUDIENCE.get(audience));
        Set<String> requested = request.getScopes().isEmpty() ? approved : request.getScopes();
        if (requested.isEmpty() || !approved.containsAll(requested)) {
            throw error(OAuth2ErrorCodes.INVALID_SCOPE, "The customer did not approve this scope for " + audience);
        }

        return delegate.authenticate(new OAuth2TokenExchangeAuthenticationToken(request.getRequestedTokenType(),
                request.getSubjectToken(), request.getSubjectTokenType(), client, request.getActorToken(),
                request.getActorTokenType(), request.getResources(), request.getAudiences(), requested,
                request.getAdditionalParameters()));
    }

    private Map<String, Object> claimsOf(String tokenValue) {
        OAuth2Authorization authorization = authorizations.findByToken(tokenValue, OAuth2TokenType.ACCESS_TOKEN);
        if (authorization == null) {
            return null;
        }
        OAuth2Authorization.Token<OAuth2Token> token = authorization.getToken(tokenValue);
        return token != null && token.isActive() ? token.getClaims() : null;
    }

    private static boolean contains(Iterable<?> values, String wanted) {
        for (Object value : values) {
            if (wanted.equals(value)) {
                return true;
            }
        }
        return false;
    }

    private static OAuth2AuthenticationException error(String code, String description) {
        return new OAuth2AuthenticationException(new OAuth2Error(code, description, null));
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return OAuth2TokenExchangeAuthenticationToken.class.isAssignableFrom(authentication);
    }
}
