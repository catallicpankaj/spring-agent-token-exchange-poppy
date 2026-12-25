package com.example.bank.agent;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import com.example.bank.agent.DownstreamAccess.Tokens;

import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;

/**
 * Everything that belongs to one request to the agent: who it is for, the internal tokens, and
 * a record of what happened.
 *
 * <p>It travels in Spring AI's tool context, which the framework hands to the tools and never sends
 * to the model. We pass it explicitly on purpose. When a reply is streamed, Spring AI runs tool
 * calls on a Reactor worker thread, and a {@code ScopedValue} bound on the request thread is not
 * visible there.
 */
class AgentTurn {

    private static final String KEY = "agentTurn";

    final String customer;
    final String personalAgent;
    final Tokens tokens;

    private final Set<String> offeredTools = new LinkedHashSet<>();
    private final List<String> executedTools = new CopyOnWriteArrayList<>();
    private final List<String> blockedTools = new CopyOnWriteArrayList<>();
    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private Paused paused;

    AgentTurn(String customer, String personalAgent, Tokens tokens) {
        this.customer = customer;
        this.personalAgent = personalAgent;
        this.tokens = tokens;
    }

    static AgentTurn from(Map<String, Object> toolContext) {
        return (AgentTurn) toolContext.get(KEY);
    }

    static AgentTurn from(Prompt prompt) {
        return from(((ToolCallingChatOptions) prompt.getOptions()).getToolContext());
    }

    Map<String, Object> asToolContext() {
        return Map.of(KEY, this);
    }

    void offered(List<String> tools) {
        offeredTools.addAll(tools);
    }

    void executed(String tool) {
        executedTools.add(tool);
    }

    void blocked(String tool) {
        blockedTools.add(tool);
    }

    int blockedCount() {
        return blockedTools.size();
    }

    void warn(String warning) {
        warnings.add(warning);
    }

    void pause(Prompt prompt, ChatResponse reply) {
        paused = new Paused(prompt, reply);
    }

    Paused paused() {
        return paused;
    }

    Trace trace() {
        return new Trace(List.copyOf(offeredTools), List.copyOf(executedTools), List.copyOf(blockedTools),
                List.copyOf(warnings));
    }

    /** The conversation and the model's reply at the moment a tool call had to wait for the customer. */
    record Paused(Prompt prompt, ChatResponse reply) {
    }

    /** Goes back to the caller so you can see what happened. A real API would only log this. */
    record Trace(List<String> offeredTools, List<String> executedTools, List<String> blockedTools,
            List<String> warnings) {
    }
}
