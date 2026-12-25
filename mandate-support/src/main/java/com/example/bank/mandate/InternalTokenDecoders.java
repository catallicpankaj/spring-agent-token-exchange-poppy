package com.example.bank.mandate;

import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/** Builds the decoder that every internal service uses for tokens from the token exchange. */
public final class InternalTokenDecoders {

    private InternalTokenDecoders() {
    }

    /**
     * Checks the signature, {@code iss}, {@code exp}, {@code aud} and {@code act}.
     * A token that fails here is not valid for this service at all, so the caller gets a 401.
     */
    public static JwtDecoder forService(String issuer, String audience, Set<String> trustedActors) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(issuer + "/oauth2/jwks").build();
        decoder.setJwtValidator(validator(issuer, audience, trustedActors));
        return decoder;
    }

    public static OAuth2TokenValidator<Jwt> validator(String issuer, String audience, Set<String> trustedActors) {
        return new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                new JwtClaimValidator<>("exp", Objects::nonNull),
                new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.equals(List.of(audience))),
                actValidator(trustedActors));
    }

    private static OAuth2TokenValidator<Jwt> actValidator(Set<String> trustedActors) {
        OAuth2Error error = new OAuth2Error("invalid_token",
                "The act claim must name a trusted service", null);
        return jwt -> {
            // Only the current actor counts here. RFC 8693 section 4.1 keeps nested actors out of
            // access decisions, so the customer's own agent goes to the audit log instead.
            String actor = Mandate.actorOf(jwt);
            return actor != null && trustedActors.contains(actor) ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(error);
        };
    }
}
