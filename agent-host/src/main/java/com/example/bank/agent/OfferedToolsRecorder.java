package com.example.bank.agent;

import java.util.List;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;

/** Sits right before the model and writes down which tools each request to it carries. */
class OfferedToolsRecorder implements CallAdvisor {

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        List<ToolCallback> offered = ((ToolCallingChatOptions) request.prompt().getOptions()).getToolCallbacks();
        if (offered != null) {
            AgentTurn.from(request.prompt()).offered(
                    offered.stream().map(tool -> tool.getToolDefinition().name()).toList());
        }
        return chain.nextCall(request);
    }

    @Override
    public String getName() {
        return "Offered tools recorder";
    }

    @Override
    public int getOrder() {
        return ToolCallingAdvisor.DEFAULT_ORDER + 1;
    }
}
