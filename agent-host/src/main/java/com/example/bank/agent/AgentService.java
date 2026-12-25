package com.example.bank.agent;

import java.util.List;
import java.util.Optional;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.model.tool.ToolCallDecision;
import org.springframework.ai.model.tool.ToolCallDecisions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

@Service
class AgentService {

    private final ChatClient chatClient;
    private final ToolCallingManager toolCalls;
    private final DownstreamAccess downstream;
    private final PendingConfirmations pending;
    private final List<ToolCallback> tools;

    AgentService(ChatClient chatClient, ToolCallingManager toolCalls, DownstreamAccess downstream,
            PendingConfirmations pending, BankTools bankTools) {
        this.chatClient = chatClient;
        this.toolCalls = toolCalls;
        this.downstream = downstream;
        this.pending = pending;
        this.tools = List.of(ToolCallbacks.from(bankTools));
    }

    AgentReply ask(Jwt poppyToken, String question) {
        AgentTurn turn = new AgentTurn(poppyToken.getSubject(), poppyToken.getClaimAsString("client_id"),
                downstream.tokensFor(poppyToken));
        return run(turn, List.of(new UserMessage(question)));
    }

    /** Continues a paused turn with the customer's answer. */
    Optional<AgentReply> resume(String id, String customer, boolean approved) {
        return pending.take(id, customer).map(turn -> {
            AgentTurn.Paused paused = turn.paused();
            AssistantMessage message = paused.reply().getResult().getOutput();
            ToolCallDecisions decisions = new ToolCallDecisions(ToolCallDecisions.toolCallKeys(message).stream()
                    .map(key -> approved ? ToolCallDecision.allow(key) : ToolCallDecision.deny(key))
                    .toList());
            return run(turn, toolCalls.executeToolCalls(paused.prompt(), paused.reply(), decisions)
                    .conversationHistory());
        });
    }

    private AgentReply run(AgentTurn turn, List<Message> messages) {
        ChatResponse response = chatClient.prompt()
                .messages(messages)
                .tools(toolsFor(turn))
                .toolContext(turn.asToolContext())
                .call()
                .chatResponse();
        if (ToolCallDecisions.isAwaitingDecision(response)) {
            return AgentReply.waiting(pending.add(turn), turn);
        }
        return AgentReply.done(response.getResult().getOutput().getText(), turn);
    }

    /** The model only learns about tools the mandate allows. */
    private List<ToolCallback> toolsFor(AgentTurn turn) {
        if (turn.tokens.mandate() == null) {
            return tools; // trap profiles
        }
        return tools.stream()
                .filter(tool -> BankTool.allowed(turn.tokens.mandate(), tool.getToolDefinition().name()))
                .toList();
    }

    record AgentReply(String status, String answer, Confirmation confirmation, AgentTurn.Trace trace) {

        static AgentReply done(String answer, AgentTurn turn) {
            return new AgentReply("DONE", answer, null, turn.trace());
        }

        static AgentReply waiting(String id, AgentTurn turn) {
            return new AgentReply("CONFIRMATION_REQUIRED", null, Confirmation.of(id, turn), turn.trace());
        }
    }

    /** What the customer sees before they say yes or no: the exact call and any warnings. */
    record Confirmation(String id, List<Call> calls, List<String> warnings) {

        static Confirmation of(String id, AgentTurn turn) {
            List<Call> calls = turn.paused().reply().getResult().getOutput().getToolCalls().stream()
                    .map(call -> new Call(call.name(), call.arguments()))
                    .toList();
            return new Confirmation(id, calls, turn.trace().warnings());
        }

        record Call(String tool, String arguments) {
        }
    }
}
