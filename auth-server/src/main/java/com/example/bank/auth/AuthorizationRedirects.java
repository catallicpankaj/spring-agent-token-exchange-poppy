package com.example.bank.auth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

/**
 * Sends the browser back to the personal agent with the {@code iss} parameter (RFC 9207), which
 * Poppy 1.0 section 4.2 requires and Spring Security 7.2.1 does not add.
 */
class AuthorizationRedirects {

    private final String issuer;

    AuthorizationRedirects(String issuer) {
        this.issuer = issuer;
    }

    void onSuccess(HttpServletRequest request, HttpServletResponse response, Authentication authentication)
            throws IOException {
        var result = (OAuth2AuthorizationCodeRequestAuthenticationToken) authentication;
        redirect(response, result, "code", result.getAuthorizationCode().getTokenValue());
    }

    void onError(HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
            throws IOException {
        var failure = (OAuth2AuthorizationCodeRequestAuthenticationException) exception;
        var authorizationRequest = failure.getAuthorizationCodeRequestAuthentication();
        // No redirect URI means the client or its redirect URI could not be trusted. Do not redirect.
        if (authorizationRequest == null || authorizationRequest.getRedirectUri() == null) {
            response.sendError(HttpServletResponse.SC_BAD_REQUEST, failure.getError().getErrorCode());
            return;
        }
        redirect(response, authorizationRequest, "error", failure.getError().getErrorCode());
    }

    private void redirect(HttpServletResponse response, OAuth2AuthorizationCodeRequestAuthenticationToken request,
            String name, String value) throws IOException {
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(request.getRedirectUri())
                .queryParam(name, encode(value))
                .queryParam("iss", encode(issuer));
        if (request.getState() != null) {
            uri.queryParam("state", encode(request.getState()));
        }
        response.sendRedirect(uri.build(true).toUriString());
    }

    private static String encode(String value) {
        return UriUtils.encode(value, StandardCharsets.UTF_8);
    }
}
