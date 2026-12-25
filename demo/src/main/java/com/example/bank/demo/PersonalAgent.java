package com.example.bank.demo;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.stream.Collectors;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;

/**
 * Maya's personal agent, reduced to the parts of Poppy 1.0 this demo needs: discovery and Direct
 * Sign-In. It does not send the Poppy-Session header (section 5.2), which a real one must.
 */
public class PersonalAgent implements AutoCloseable {

    static final String CLIENT_ID = "https://agent.example/agent.json";
    static final String REDIRECT_URI = "http://127.0.0.1:8099/callback";

    private final ECKey es256;
    private final RSAKey ps384;
    private final HttpServer server;
    private final BlockingQueue<URI> callbacks = new LinkedBlockingQueue<>();

    /** @param port where the agent publishes its public keys and receives the sign-in redirect */
    public PersonalAgent(int port) throws JOSEException, IOException {
        // New keys on every start need new key ids, or the auth server would check with a cached key.
        this.es256 = new ECKeyGenerator(Curve.P_256).keyIDFromThumbprint(true).generate();
        this.ps384 = new RSAKeyGenerator(2048).keyIDFromThumbprint(true).generate();
        // In a container this has to be 0.0.0.0, or a browser on the host can't reach the callback.
        String address = System.getProperty("agent.bind", "127.0.0.1");
        this.server = HttpServer.create(new InetSocketAddress(address, port), 0);
        byte[] jwks = new JWKSet(List.of(es256, ps384)).toPublicJWKSet().toString().getBytes(StandardCharsets.UTF_8);
        server.createContext("/jwks.json", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, jwks.length);
            exchange.getResponseBody().write(jwks);
            exchange.close();
        });
        server.createContext("/callback", exchange -> {
            callbacks.add(exchange.getRequestURI());
            byte[] page = "Signed in. You can go back to the terminal.".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, page.length);
            exchange.getResponseBody().write(page);
            exchange.close();
        });
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    URI nextCallback() throws InterruptedException {
        return callbacks.take();
    }

    /** What the agent knows about the bank after discovery. */
    public record Bank(String url, String issuer, String authorizationEndpoint, String tokenEndpoint, JsonNode poppy) {
    }

    /** Reads poppy.json and makes the checks from Poppy 1.0 sections 3 and 3.2. */
    public Bank discover(String bankUrl) {
        JsonNode poppy = Http.get(bankUrl + "/.well-known/poppy.json", null).json();
        require(poppy.at("/protocol_version").asString().startsWith("1."), "unknown protocol version");
        require(poppy.at("/organization/domain").asString().equals(URI.create(bankUrl).getAuthority()),
                "poppy.json speaks for another domain");

        JsonNode resource = Http.get(bankUrl + "/.well-known/oauth-protected-resource", null).json();
        require(resource.at("/resource").asString().equals(bankUrl), "resource metadata is for another resource");
        String issuer = resource.at("/authorization_servers/0").asString();
        require(poppy.at("/auth/issuer").asString().equals(issuer), "poppy.json names another issuer");

        JsonNode metadata = Http.get(issuer + "/.well-known/oauth-authorization-server", null).json();
        require(metadata.at("/issuer").asString().equals(issuer), "issuer does not match its metadata");
        require(contains(metadata.at("/protected_resources"), bankUrl), "the issuer does not list this bank");
        return new Bank(bankUrl, issuer, metadata.at("/authorization_endpoint").asString(),
                metadata.at("/token_endpoint").asString(), poppy);
    }

    /** One sign-in attempt. The verifier and state stay with the agent. */
    public record SignIn(Bank bank, String authorizationUrl, String verifier, String state) {
    }

    public SignIn startSignIn(Bank bank, String scope) {
        String verifier = random();
        String state = random();
        Map<String, String> query = new LinkedHashMap<>();
        query.put("response_type", "code");
        query.put("client_id", CLIENT_ID);
        query.put("redirect_uri", REDIRECT_URI);
        query.put("scope", scope);
        query.put("state", state);
        query.put("code_challenge", sha256(verifier));
        query.put("code_challenge_method", "S256");
        return new SignIn(bank, bank.authorizationEndpoint() + "?" + Http.encode(query), verifier, state);
    }

    public record Tokens(String accessToken, String refreshToken, String scope) {
    }

    /** Swaps the code in the redirect for tokens, after the state and iss checks. */
    public Tokens finishSignIn(SignIn signIn, URI callback) {
        Map<String, String> query = queryOf(callback);
        require(signIn.state().equals(query.get("state")), "state does not match");
        require(signIn.bank().issuer().equals(query.get("iss")), "iss does not match (RFC 9207)");
        require(query.containsKey("code"), "sign-in failed: " + query.get("error"));

        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("code", query.get("code"));
        form.put("redirect_uri", REDIRECT_URI);
        form.put("code_verifier", signIn.verifier());
        return tokens(tokenRequest(signIn.bank(), form, assertion(JWSAlgorithm.ES256, signIn.bank().issuer())));
    }

    /** Asks for a new access token, with fewer scopes if the task needs less (Poppy 1.0 section 4.4). */
    public Tokens refresh(Bank bank, Tokens tokens, String scope) {
        return tokens(tokenRequest(bank, Map.of("grant_type", "refresh_token", "refresh_token", tokens.refreshToken(),
                "scope", scope), assertion(JWSAlgorithm.PS384, bank.issuer())));
    }

    /** Asks the bank's agent a question. */
    public JsonNode ask(String agentHostUrl, Tokens tokens, String question) {
        Http.Response response = Http.postJson(agentHostUrl + "/agent/messages", Http.bearer(tokens.accessToken()),
                Map.of("message", question));
        require(response.status() == 200, "the bank answered " + response.status() + ": " + response.text());
        return response.json();
    }

    Http.Response tokenRequest(Bank bank, Map<String, String> grant, String assertion) {
        Map<String, String> form = new LinkedHashMap<>(grant);
        form.put("client_id", CLIENT_ID);
        form.put("client_assertion_type", "urn:ietf:params:oauth:client-assertion-type:jwt-bearer");
        form.put("client_assertion", assertion);
        return Http.postForm(bank.tokenEndpoint(), null, form);
    }

    /** A client assertion for private_key_jwt. Poppy 1.0 section 4.1: aud is the issuer, as one string. */
    String assertion(JWSAlgorithm algorithm, String audience) {
        Instant now = Instant.now();
        boolean ec = algorithm.equals(JWSAlgorithm.ES256);
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(algorithm).keyID(ec ? es256.getKeyID() : ps384.getKeyID()).build(),
                new JWTClaimsSet.Builder().issuer(CLIENT_ID).subject(CLIENT_ID).audience(audience)
                        .issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(60)))
                        .jwtID(UUID.randomUUID().toString()).build());
        try {
            jwt.sign(ec ? new ECDSASigner(es256) : new RSASSASigner(ps384));
        }
        catch (JOSEException ex) {
            throw new IllegalStateException(ex);
        }
        return jwt.serialize();
    }

    static Map<String, String> queryOf(URI uri) {
        return Arrays.stream(uri.getRawQuery().split("&"))
                .map(pair -> pair.split("=", 2))
                .collect(Collectors.toMap(pair -> pair[0],
                        pair -> java.net.URLDecoder.decode(pair[1], StandardCharsets.UTF_8)));
    }

    private static Tokens tokens(Http.Response response) {
        require(response.status() == 200, "token request failed: " + response.text());
        JsonNode json = response.json();
        return new Tokens(json.get("access_token").asString(), json.get("refresh_token").asString(),
                json.get("scope").asString());
    }

    private static boolean contains(JsonNode array, String wanted) {
        for (JsonNode value : array) {
            if (value.asString().equals(wanted)) {
                return true;
            }
        }
        return false;
    }

    private static void require(boolean condition, String problem) {
        if (!condition) {
            throw new IllegalStateException(problem);
        }
    }

    private static String random() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String value) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII)));
        }
        catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
