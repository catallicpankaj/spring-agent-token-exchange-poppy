package com.example.bank.auth;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.authentication.JwtClientAssertionAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenExchangeAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;

@Configuration
class SecurityConfig {

    @Bean
    AuthorizationServerSettings authorizationServerSettings(BankAuthProperties bank) {
        return AuthorizationServerSettings.builder().issuer(bank.issuer()).build();
    }

    @Bean
    OAuth2AuthorizationService authorizations() {
        return new InMemoryOAuth2AuthorizationService();
    }

    @Bean
    @Order(1)
    SecurityFilterChain authorizationServer(HttpSecurity http, BankAuthProperties bank,
            OAuth2AuthorizationService authorizations) {
        AuthorizationRedirects redirects = new AuthorizationRedirects(bank.issuer());

        http.oauth2AuthorizationServer(server -> {
            http.securityMatcher(server.getEndpointsMatcher());
            server.clientAuthentication(client -> client.authenticationProviders(providers -> providers.forEach(provider -> {
                if (provider instanceof JwtClientAssertionAuthenticationProvider assertions) {
                    assertions.setJwtDecoderFactory(new ClientAssertionDecoders(bank.issuer()));
                }
            })));
            server.authorizationEndpoint(endpoint -> endpoint
                    .authorizationResponseHandler(redirects::onSuccess)
                    .errorResponseHandler(redirects::onError));
            server.tokenEndpoint(endpoint -> endpoint.authenticationProviders(providers -> providers.replaceAll(
                    provider -> provider instanceof OAuth2TokenExchangeAuthenticationProvider exchange
                            ? new MandateTokenExchangeProvider(exchange, authorizations, bank.frontDoor())
                            : provider)));
            // RFC 8414 metadata, with the fields Poppy 1.0 section 3.2 needs.
            server.authorizationServerMetadataEndpoint(endpoint -> endpoint
                    .authorizationServerMetadataCustomizer(metadata -> metadata
                            .scope(Clients.READ_SCOPE)
                            .scope(Clients.SEND_SCOPE)
                            .claim("protected_resources", List.of(bank.frontDoor()))
                            .claim("token_endpoint_auth_signing_alg_values_supported", List.of("ES256", "PS384"))
                            .claim("authorization_response_iss_parameter_supported", true)));
        });
        http.authorizeHttpRequests(requests -> requests.anyRequest().authenticated());
        http.exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
                new LoginUrlAuthenticationEntryPoint("/login"), new MediaTypeRequestMatcher(MediaType.TEXT_HTML)));
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain loginPage(HttpSecurity http) {
        return http
                .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                .formLogin(Customizer.withDefaults())
                .build();
    }
}
