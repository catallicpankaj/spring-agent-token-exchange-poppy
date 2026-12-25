package com.example.bank.auth;

import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.stereotype.Component;

/**
 * Remembers no consent, so the customer sees the consent page on every sign-in. Spring's default
 * remembers it and approves the same scopes silently the next time. That is a poor fit for a scope
 * that moves money, and Poppy 1.0 section 4.2 says a bank should show the page when the agent asks
 * for it with {@code prompt=consent}.
 */
@Component
class AskEveryTime implements OAuth2AuthorizationConsentService {

    @Override
    public void save(OAuth2AuthorizationConsent consent) {
        // Nothing to remember. The approved scopes are stored with the authorization itself.
    }

    @Override
    public void remove(OAuth2AuthorizationConsent consent) {
        // Nothing was saved.
    }

    @Override
    public OAuth2AuthorizationConsent findById(String registeredClientId, String principalName) {
        return null;
    }
}
