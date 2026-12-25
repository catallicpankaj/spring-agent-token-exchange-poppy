package com.example.bank.payments;

import java.math.BigDecimal;

import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Decides whether a token allows a request, and whose account the request is about.
 * There are two of these so the tests can run the same attack against the old setup and the new one.
 */
interface AccessPolicy {

    /**
     * @param customerHeader the X-Customer-Id header, which the caller controls
     * @return the customer whose transfers may be listed
     */
    String customerForRead(Jwt jwt, String customerHeader);

    /** @return the customer whose money may be sent */
    String customerForTransfer(Jwt jwt, String customerHeader, BigDecimal amount);
}
