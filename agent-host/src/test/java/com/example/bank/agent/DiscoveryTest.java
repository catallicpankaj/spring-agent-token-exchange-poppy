package com.example.bank.agent;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DiscoveryTest {

    @Autowired
    MockMvc mvc;

    @Test
    void poppyJsonUsesThe10FieldNames() throws Exception {
        mvc.perform(get("/.well-known/poppy.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.protocol_version").value("1.0"))
                .andExpect(jsonPath("$.organization.domain").value("localhost:8080"))
                .andExpect(jsonPath("$.auth.issuer").value("http://localhost:9000"))
                .andExpect(jsonPath("$.auth.scopes['transactions:read']").isString())
                .andExpect(jsonPath("$.auth.scope_hints['transactions:read'].changes").value("none"))
                .andExpect(jsonPath("$.auth.scope_hints['payments:send'].changes").value("irreversible"))
                .andExpect(jsonPath("$.auth.scope_hints['payments:send'].personal_data").value(true))
                .andExpect(jsonPath("$.apis[0].type").value("openapi"))
                .andExpect(jsonPath("$.version").doesNotExist())
                .andExpect(jsonPath("$.auth.handshake_endpoint").doesNotExist());
    }

    @Test
    void protectedResourceMetadataNamesTheIssuer() throws Exception {
        mvc.perform(get("/.well-known/oauth-protected-resource"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resource").value("http://localhost:8080"))
                .andExpect(jsonPath("$.authorization_servers", contains("http://localhost:9000")))
                .andExpect(jsonPath("$.scopes_supported", containsInAnyOrder("transactions:read", "payments:send")))
                .andExpect(jsonPath("$.tls_client_certificate_bound_access_tokens").value(false));
    }

    @Test
    void theOldHandshakeIsGone() throws Exception {
        mvc.perform(post("/api/pap/handshake")).andExpect(status().isUnauthorized());
    }
}
