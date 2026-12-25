package com.example.bank.auth;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class MetadataTest {

    @Autowired
    MockMvc mvc;

    @Test
    void metadataHasTheFieldsPoppyNeeds() throws Exception {
        mvc.perform(get("/.well-known/oauth-authorization-server"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.issuer").value("http://localhost:9000"))
                .andExpect(jsonPath("$.protected_resources", contains("http://localhost:8080")))
                .andExpect(jsonPath("$.grant_types_supported", hasItems("authorization_code", "refresh_token")))
                // Listing the device grant would tell agents that the bank offers Device Sign-In.
                .andExpect(jsonPath("$.grant_types_supported",
                        not(hasItem("urn:ietf:params:oauth:grant-type:device_code"))))
                .andExpect(jsonPath("$.token_endpoint_auth_signing_alg_values_supported", hasItems("ES256", "PS384")))
                .andExpect(jsonPath("$.revocation_endpoint").exists())
                .andExpect(jsonPath("$.scopes_supported", hasItems("transactions:read", "payments:send")));
    }
}
