package com.example.bank.agent;

import com.example.bank.mandate.Mandate;

import org.springframework.security.oauth2.jwt.Jwt;

/** Gets the tokens the agent host sends to the services behind it. */
interface DownstreamAccess {

    Tokens tokensFor(Jwt poppyToken);

    /**
     * @param mandate what the internal tokens allow, or {@code null} in the two trap profiles,
     * where nobody checks
     */
    record Tokens(String transactions, String payments, Mandate mandate) {
    }
}
