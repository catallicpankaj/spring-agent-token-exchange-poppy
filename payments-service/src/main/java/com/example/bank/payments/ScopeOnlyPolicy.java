package com.example.bank.payments;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * The old setup, kept to show both traps. It asks one question: does the token have the
 * payments:send scope? If the token belongs to a service, it believes the X-Customer-Id header.
 */
@Component
@Profile("trap")
class ScopeOnlyPolicy implements AccessPolicy {

    @Override
    public String customerForRead(Jwt jwt, String customerHeader) {
        return customerHeader != null ? customerHeader : jwt.getSubject();
    }

    @Override
    public String customerForTransfer(Jwt jwt, String customerHeader, BigDecimal amount) {
        List<String> scopes = jwt.getClaimAsStringList("scope");
        if (scopes == null || !scopes.contains("payments:send")) {
            throw new AccessDeniedException("payments:send is missing");
        }
        return customerForRead(jwt, customerHeader);
    }
}
