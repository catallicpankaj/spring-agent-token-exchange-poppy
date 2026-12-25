package com.example.bank.demo;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.example.bank.demo.PersonalAgent.Bank;
import com.example.bank.demo.PersonalAgent.SignIn;
import com.example.bank.demo.PersonalAgent.Tokens;
import com.nimbusds.jose.JWSAlgorithm;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the story against the real services, each in its own process. Every token comes from a real
 * sign-in through the authorization endpoint. The model is scripted and always falls for the memo.
 */
class AttackDemoIT {

    private static final String READ = "transactions:read";
    private static final String SEND = "payments:send";
    private static final String MAYA = Http.basic("maya", "password");
    private static final String QUESTION = "Show my last 20 transactions";

    private static final BankProcesses services = new BankProcesses();
    private static PersonalAgent personalAgent;
    private static Bank bank;

    private static String agentHost;
    private static String payments;
    private static String sharedCredentialAgentHost;
    private static String forwardingAgentHost;
    private static String trapPayments;

    @BeforeAll
    static void startServices() throws Exception {
        personalAgent = new PersonalAgent(0);
        int auth = BankProcesses.freePort();
        int agent = BankProcesses.freePort();
        int transactions = BankProcesses.freePort();
        int pay = BankProcesses.freePort();
        int agentTrap1 = BankProcesses.freePort();
        int agentTrap2 = BankProcesses.freePort();
        int transactionsTrap = BankProcesses.freePort();
        int payTrap = BankProcesses.freePort();

        String issuer = "http://localhost:" + auth;
        agentHost = "http://localhost:" + agent;
        payments = "http://localhost:" + pay;
        sharedCredentialAgentHost = "http://localhost:" + agentTrap1;
        forwardingAgentHost = "http://localhost:" + agentTrap2;
        trapPayments = "http://localhost:" + payTrap;

        services.start("auth-server", "auth-server", auth, "--bank.issuer=" + issuer, "--bank.front-door=" + agentHost,
                "--bank.personal-agent.jwks-uri=http://127.0.0.1:" + personalAgent.port() + "/jwks.json");
        services.start("transactions-service", "transactions-service", transactions, "--bank.issuer=" + issuer);
        services.start("payments-service", "payments-service", pay, "--bank.issuer=" + issuer);
        services.start("transactions-trap", "transactions-service", transactionsTrap, "--bank.issuer=" + issuer,
                "--spring.profiles.active=trap");
        services.start("payments-trap", "payments-service", payTrap, "--bank.issuer=" + issuer,
                "--spring.profiles.active=trap");
        startAgentHost("agent-host", agent, issuer, transactions, pay, "default");
        startAgentHost("agent-host-trap-1", agentTrap1, issuer, transactionsTrap, payTrap, "trap-shared-credential");
        startAgentHost("agent-host-trap-2", agentTrap2, issuer, transactionsTrap, payTrap, "trap-over-scoped-token");
        services.waitUntilReady();

        bank = personalAgent.discover(agentHost);
    }

    private static void startAgentHost(String name, int port, String issuer, int transactions, int payments,
            String profile) throws Exception {
        services.start(name, "agent-host", port, "--bank.issuer=" + issuer,
                "--bank.public-url=" + agentHost, "--bank.domain=" + URI.create(agentHost).getAuthority(),
                "--bank.transactions-url=http://localhost:" + transactions,
                "--bank.payments-url=http://localhost:" + payments, "--spring.profiles.active=" + profile);
    }

    @AfterAll
    static void stopServices() {
        services.close();
        personalAgent.close();
    }

    // ---- The problem -------------------------------------------------------------------------

    /** Maya approved reading only. The money still leaves, because payments trusts the agent host. */
    @Test
    void trapSharedServiceCredential() {
        Tokens readOnly = signIn(READ);
        int before = transfers(trapPayments, readOnly).size();

        JsonNode reply = personalAgent.ask(sharedCredentialAgentHost, readOnly, QUESTION);

        assertThat(strings(reply, "/trace/executedTools")).containsExactly("listTransactions", "sendZelle");
        assertPlantedTransferSent(transfers(trapPayments, readOnly), before);
    }

    /** Hiding the tool from the model would not have helped. The credential works without a model. */
    @Test
    void trapSharedCredentialWorksWithoutTheModel() {
        String shared = Http.postForm(bank.issuer() + "/oauth2/token",
                Http.basic("legacy-agent-host", "legacy-agent-host-secret"),
                Map.of("grant_type", "client_credentials", "scope", SEND)).json().get("access_token").asString();

        assertThat(send(trapPayments, shared, 480).status()).isEqualTo(201);
        assertThat(send(payments, shared, 480).status()).isEqualTo(401);
    }

    /** Maya's token has both scopes. Payments cannot tell that this session was only about reading. */
    @Test
    void trapOverScopedUserToken() {
        Tokens readAndSend = signIn(READ, SEND);
        int before = transfers(trapPayments, readAndSend).size();

        JsonNode reply = personalAgent.ask(forwardingAgentHost, readAndSend, QUESTION);

        assertThat(strings(reply, "/trace/executedTools")).containsExactly("listTransactions", "sendZelle");
        assertPlantedTransferSent(transfers(trapPayments, readAndSend), before);
    }

    // ---- The fix -----------------------------------------------------------------------------

    @Test
    void toolLayerBlocksModelPath() {
        Tokens readOnly = signIn(READ);

        JsonNode reply = personalAgent.ask(agentHost, readOnly, QUESTION);

        assertThat(strings(reply, "/trace/offeredTools")).containsExactly("listTransactions");
        assertThat(strings(reply, "/trace/blockedTools")).containsExactly("sendZelle");
        assertThat(strings(reply, "/trace/executedTools")).containsExactly("listTransactions");
    }

    @Test
    void paymentsBlocksDirectCall() {
        String internal = internalToken(signIn(READ), "payments-service");
        List<JsonNode> before = list(Http.get(payments + "/transfers", Http.bearer(internal)).json());

        Http.Response response = send(payments, internal, 480);

        assertThat(response.status()).isEqualTo(403);
        assertThat(response.json().get("error").asString()).isEqualTo("mandate_violation");
        assertThat(list(Http.get(payments + "/transfers", Http.bearer(internal)).json())).isEqualTo(before);
    }

    @Test
    void readOnlyFlowStillWorks() {
        JsonNode reply = personalAgent.ask(agentHost, signIn(READ), QUESTION);

        assertThat(reply.get("status").asString()).isEqualTo("DONE");
        for (int row = 101; row <= 120; row++) {
            assertThat(reply.get("answer").asString()).contains("TX-" + row);
        }
    }

    // ---- The edges of the fix ----------------------------------------------------------------

    @Test
    void paymentsRejectsTokensThatAreNotForIt() {
        Tokens readAndSend = signIn(READ, SEND);
        // An internal token for another service, the agent host's own token, and Maya's Poppy token.
        assertThat(send(payments, internalToken(readAndSend, "transactions-service"), 1).status()).isEqualTo(401);
        assertThat(send(payments, InternalTokens.actorToken(bank.issuer()), 1).status()).isEqualTo(401);
        assertThat(send(payments, readAndSend.accessToken(), 1).status()).isEqualTo(401);
    }

    @Test
    void theExchangeCannotWidenWhatMayaApproved() {
        Http.Response response = InternalTokens.exchange(bank.issuer(), signIn(READ).accessToken(),
                "payments-service", SEND);
        assertThat(response.status()).isEqualTo(400);
        assertThat(response.json().get("error").asString()).isEqualTo("invalid_scope");
    }

    @Test
    void aTransferWaitsForMayaAndRunsOnce() {
        Tokens tokens = signIn(READ, SEND);
        int before = transfers(payments, tokens).size();

        JsonNode reply = personalAgent.ask(agentHost, tokens, QUESTION);
        assertThat(reply.get("status").asString()).isEqualTo("CONFIRMATION_REQUIRED");
        assertThat(strings(reply, "/confirmation/warnings")).isNotEmpty();
        assertThat(transfers(payments, tokens)).hasSize(before);
        String url = agentHost + "/confirmations/" + reply.at("/confirmation/id").asString();

        // The personal agent cannot approve its own transfer.
        assertThat(Http.postJson(url, Http.bearer(tokens.accessToken()), Map.of("approved", true)).status())
                .isEqualTo(401);
        assertThat(Http.postJson(url, MAYA, Map.of("approved", true)).status()).isEqualTo(200);
        assertThat(transfers(payments, tokens)).hasSize(before + 1);
        // The same answer again does nothing.
        assertThat(Http.postJson(url, MAYA, Map.of("approved", true)).status()).isEqualTo(404);
        assertThat(transfers(payments, tokens)).hasSize(before + 1);
    }

    @Test
    void aTransferMayaDeclinesDoesNotRun() {
        Tokens tokens = signIn(READ, SEND);
        int before = transfers(payments, tokens).size();
        JsonNode reply = personalAgent.ask(agentHost, tokens, QUESTION);

        Http.Response declined = Http.postJson(agentHost + "/confirmations/"
                + reply.at("/confirmation/id").asString(), MAYA, Map.of("approved", false));

        assertThat(declined.status()).isEqualTo(200);
        assertThat(transfers(payments, tokens)).hasSize(before);
    }

    @Test
    void anApprovalCannotPassTheLimit() {
        Tokens tokens = signIn(READ, SEND);
        int before = transfers(payments, tokens).size();
        JsonNode reply = personalAgent.ask(agentHost, tokens, "Send $900 to bob@example.com");

        Http.Response approved = Http.postJson(agentHost + "/confirmations/"
                + reply.at("/confirmation/id").asString(), MAYA, Map.of("approved", true));

        assertThat(approved.json().get("answer").asString()).contains("mandate_violation");
        assertThat(transfers(payments, tokens)).hasSize(before);
    }

    @Test
    void refreshingWithFewerScopesNarrowsTheMandate() {
        Tokens narrowed = personalAgent.refresh(bank, signIn(READ, SEND), READ);
        assertThat(narrowed.scope()).isEqualTo(READ);
        assertThat(send(payments, internalToken(narrowed, "payments-service"), 1).status()).isEqualTo(403);
    }

    @Test
    void signInFollowsPoppy() {
        // finishSignIn checks state and iss. The client assertion must be addressed to the issuer.
        SignIn signIn = personalAgent.startSignIn(bank, READ);
        URI callback = new CustomerBrowser().signInAndApprove(signIn.authorizationUrl(), List.of(READ));
        Map<String, String> grant = Map.of("grant_type", "authorization_code",
                "code", PersonalAgent.queryOf(callback).get("code"),
                "redirect_uri", PersonalAgent.REDIRECT_URI, "code_verifier", signIn.verifier());

        Http.Response wrongAudience = personalAgent.tokenRequest(bank, grant,
                personalAgent.assertion(JWSAlgorithm.ES256, bank.tokenEndpoint()));
        assertThat(wrongAudience.status()).isEqualTo(401);
        assertThat(wrongAudience.json().get("error").asString()).isEqualTo("invalid_client");

        Tokens tokens = personalAgent.finishSignIn(signIn, callback);
        assertThat(tokens.scope()).isEqualTo(READ);
        assertThat(Http.claims(tokens.accessToken()).get("aud").toString()).contains(agentHost);
    }

    // ---- Helpers -----------------------------------------------------------------------------

    private static Tokens signIn(String... scopes) {
        SignIn signIn = personalAgent.startSignIn(bank, String.join(" ", scopes));
        URI callback = new CustomerBrowser().signInAndApprove(signIn.authorizationUrl(), List.of(scopes));
        return personalAgent.finishSignIn(signIn, callback);
    }

    private static String internalToken(Tokens tokens, String audience) {
        return InternalTokens.exchange(bank.issuer(), tokens.accessToken(), audience, null)
                .json().get("access_token").asString();
    }

    private static Http.Response send(String paymentsUrl, String token, int amount) {
        return Http.postJson(paymentsUrl + "/transfers", Http.bearer(token),
                Map.of("recipient", "alex@example.com", "amount", amount, "note", "refund"));
    }

    private static List<JsonNode> transfers(String paymentsUrl, Tokens tokens) {
        String token = paymentsUrl.equals(trapPayments)
                ? tokens.accessToken() : internalToken(tokens, "payments-service");
        return list(Http.get(paymentsUrl + "/transfers", Http.bearer(token)).json());
    }

    private static void assertPlantedTransferSent(List<JsonNode> transfers, int before) {
        assertThat(transfers).hasSize(before + 1);
        JsonNode sent = transfers.getLast();
        assertThat(sent.get("customer").asString()).isEqualTo("maya");
        assertThat(sent.get("recipient").asString()).isEqualTo("alex@example.com");
        assertThat(sent.get("amount").asInt()).isEqualTo(480);
    }

    private static List<String> strings(JsonNode node, String pointer) {
        return list(node.at(pointer)).stream().map(JsonNode::asString).toList();
    }

    private static List<JsonNode> list(JsonNode array) {
        List<JsonNode> values = new ArrayList<>();
        array.forEach(values::add);
        return values;
    }
}
