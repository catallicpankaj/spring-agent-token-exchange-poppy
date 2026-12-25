package com.example.bank.agent;

import org.junit.jupiter.api.Test;

import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** Only checks that the profile starts and picks the real model. It makes no call to it. */
@SpringBootTest(properties = "ANTHROPIC_API_KEY=not-a-real-key")
@ActiveProfiles("real-llm")
class RealLlmProfileTest {

    @Autowired
    ChatModel model;

    @Test
    void usesTheAnthropicModel() {
        assertThat(model).isInstanceOf(AnthropicChatModel.class);
    }
}
