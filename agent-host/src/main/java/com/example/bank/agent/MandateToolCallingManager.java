package com.example.bank.agent;

import java.util.List;

import com.example.bank.agent.BehaviorMonitor.Finding;
import com.example.bank.mandate.Mandate;
import com.example.bank.mandate.MandateViolationException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallConfirmationRequiredException;
import org.springframework.ai.model.tool.ToolCallDecision;
import org.springframework.ai.model.tool.ToolCallDecisions;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.definition.ToolDefinition;

/**
 * Checks every tool call against the mandate before Spring AI's own manager runs it. The model may
 * ask for a tool that was never offered, so hiding a tool is not enough.
 */
class MandateToolCallingManager implements ToolCallingManager {

    private static final Logger log = LoggerFactory.getLogger(MandateToolCallingManager.class);

    private final ToolCallingManager delegate;
    private final BehaviorMonitor behavior;
    private final int maxToolCalls;

    MandateToolCallingManager(ToolCallingManager delegate, BehaviorMonitor behavior, int maxToolCalls) {
        this.delegate = delegate;
        this.behavior = behavior;
        this.maxToolCalls = maxToolCalls;
    }

    @Override
    public List<ToolDefinition> resolveToolDefinitions(ToolCallingChatOptions options) {
        Mandate mandate = AgentTurn.from(options.getToolContext()).tokens.mandate();
        return delegate.resolveToolDefinitions(options).stream()
                .filter(tool -> BankTool.allowed(mandate, tool.name()))
                .toList();
    }

    @Override
    public ToolExecutionResult executeToolCalls(Prompt prompt, ChatResponse reply) {
        AgentTurn turn = AgentTurn.from(prompt);
        AssistantMessage message = toolCallMessage(reply);

        boolean blocked = false;
        for (ToolCall call : message.getToolCalls()) {
            blocked |= !passes(turn, call);
        }
        if (blocked) {
            // Spring AI does not count denied calls against its limits, so a model that keeps asking
            // for a blocked tool would loop forever without this.
            if (turn.blockedCount() > maxToolCalls) {
                throw new MandateViolationException("The model kept asking for tools it may not use");
            }
            return delegate.executeToolCalls(prompt, reply, denyAll(message));
        }

        try {
            return delegate.executeToolCalls(prompt, reply);
        }
        catch (ToolCallConfirmationRequiredException waiting) {
            turn.pause(prompt, reply);
            throw waiting;
        }
    }

    /** Runs calls the customer decided on. An approval cannot widen the mandate, so we check again. */
    @Override
    public ToolExecutionResult executeToolCalls(Prompt prompt, ChatResponse reply, ToolCallDecisions decisions) {
        Mandate mandate = AgentTurn.from(prompt).tokens.mandate();
        for (ToolCall call : toolCallMessage(reply).getToolCalls()) {
            if (!BankTool.allowed(mandate, call.name())) {
                throw new MandateViolationException("The mandate does not allow " + call.name());
            }
        }
        return delegate.executeToolCalls(prompt, reply, decisions);
    }

    private boolean passes(AgentTurn turn, ToolCall call) {
        Finding finding = BankTool.named(call.name())
                .map(tool -> behavior.check(turn.customer, turn.personalAgent, tool))
                .orElse(Finding.NOTHING);
        if (finding == Finding.READ_THEN_WRITE) {
            turn.warn("The agent asked for " + call.name() + " after it read the transactions");
        }
        if (BankTool.allowed(turn.tokens.mandate(), call.name()) && finding != Finding.LIST_BURST) {
            return true;
        }
        turn.blocked(call.name());
        log.warn("TOOL_BLOCKED customer={} personalAgent={} tool={} finding={}",
                turn.customer, turn.personalAgent, call.name(), finding);
        return false;
    }

    /** One bad call denies the whole batch. The model gets a message and can still answer. */
    private static ToolCallDecisions denyAll(AssistantMessage message) {
        return new ToolCallDecisions(ToolCallDecisions.toolCallKeys(message).stream()
                .map(key -> ToolCallDecision.deny(key, "Blocked. The customer did not allow this."))
                .toList());
    }

    private static AssistantMessage toolCallMessage(ChatResponse reply) {
        return reply.getResults().stream()
                .map(generation -> generation.getOutput())
                .filter(AssistantMessage::hasToolCalls)
                .findFirst()
                .orElseThrow();
    }
}
