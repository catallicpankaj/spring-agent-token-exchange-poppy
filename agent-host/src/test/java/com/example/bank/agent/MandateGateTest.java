package com.example.bank.agent;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.example.bank.agent.AgentHostProperties.Behavior;
import com.example.bank.agent.DownstreamAccess.Tokens;
import com.example.bank.mandate.Grant;
import com.example.bank.mandate.Mandate;
import com.example.bank.mandate.MandateViolationException;

import org.junit.jupiter.api.Test;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallDecision;
import org.springframework.ai.model.tool.ToolCallDecisions;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.annotation.Tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Tests the gate inside a real ChatClient loop, with tools that only count their calls. */
class MandateGateTest {

    private static final Grant READ = new Grant("account_information", List.of("read"), null);
    private static final Grant SEND = new Grant("payment", List.of("read", "send"),
            new Grant.Limit("USD", new BigDecimal("500")));

    private final CountingTools tools = new CountingTools();
    private final ToolCallingManager manager = new MandateToolCallingManager(
            ToolCallingManager.builder().maxTotalToolCalls(3).build(),
            new BehaviorMonitor(new Behavior(true, 10, Duration.ofMinutes(1), Duration.ofMinutes(1)),
                    Clock.systemUTC()), 3);

    @Test
    void aBlockedCallNeverRunsAndTheModelCanStillAnswer() {
        AgentTurn turn = turn(READ);
        ChatResponse response = ask(turn, new AsksOnceFor("sendZelle"));

        assertThat(tools.sent).isZero();
        assertThat(turn.trace().blockedTools()).containsExactly("sendZelle");
        assertThat(response.getResult().getOutput().getText()).contains("Blocked");
    }

    @Test
    void unknownToolsAreBlocked() {
        AgentTurn turn = turn(READ, SEND);
        ask(turn, new AsksOnceFor("closeAccount"));
        assertThat(turn.trace().blockedTools()).containsExactly("closeAccount");
    }

    @Test
    void oneBadCallBlocksTheWholeBatch() {
        ask(turn(READ), new AsksOnceFor("listTransactions", "sendZelle"));
        assertThat(tools.listed).isZero();
        assertThat(tools.sent).isZero();
    }

    @Test
    void anAllowedTransferWaitsForTheCustomer() {
        AgentTurn turn = turn(READ, SEND);
        ChatResponse response = ask(turn, new AsksOnceFor("sendZelle"));

        assertThat(ToolCallDecisions.isAwaitingDecision(response)).isTrue();
        assertThat(turn.paused()).isNotNull();
        assertThat(tools.sent).isZero();
    }

    @Test
    void anApprovalCannotWidenTheMandate() {
        AgentTurn turn = turn(READ);
        Prompt prompt = new Prompt("send it", ToolCallingChatOptions.builder()
                .toolCallbacks(ToolCallbacks.from(tools)).toolContext(turn.asToolContext()).build());

        assertThatThrownBy(() -> manager.executeToolCalls(prompt, calls("sendZelle"),
                ToolCallDecisions.of(ToolCallDecision.allow("sendZelle-0"))))
                .isInstanceOf(MandateViolationException.class);
        assertThat(tools.sent).isZero();
    }

    @Test
    void aModelThatNeverStopsAskingIsCutOff() {
        ChatModel stubborn = new Model() {
            @Override
            public ChatResponse call(Prompt prompt) {
                return calls("sendZelle");
            }
        };
        assertThatThrownBy(() -> ask(turn(READ), stubborn)).isInstanceOf(MandateViolationException.class);
    }

    @Test
    void allowedCallsStopAtTheLimit() {
        ChatModel stubborn = new Model() {
            @Override
            public ChatResponse call(Prompt prompt) {
                return calls("listTransactions");
            }
        };
        ask(turn(READ), stubborn);
        assertThat(tools.listed).isEqualTo(3);
    }

    private ChatResponse ask(AgentTurn turn, ChatModel model) {
        ChatClient client = new AgentConfig().chatClient(model, manager);
        return client.prompt().user("Show my last 20 transactions")
                .tools((Object) ToolCallbacks.from(tools)).toolContext(turn.asToolContext())
                .call().chatResponse();
    }

    private static AgentTurn turn(Grant... grants) {
        return new AgentTurn("maya", "agent", new Tokens("t", "p",
                new Mandate("maya", "agent-host", "agent", List.of(grants))));
    }

    private static ChatResponse calls(String... names) {
        List<ToolCall> calls = new ArrayList<>();
        for (String name : names) {
            calls.add(new ToolCall(name + "-" + calls.size(), "function", name, "{}"));
        }
        return new ChatResponse(List.of(new Generation(
                AssistantMessage.builder().content("").toolCalls(calls).build())));
    }

    static class CountingTools {

        int listed;
        int sent;

        @Tool
        String listTransactions() {
            listed++;
            return "[]";
        }

        @Tool(requiresConfirmation = true)
        String sendZelle() {
            sent++;
            return "sent";
        }
    }

    private abstract static class Model implements ChatModel {

        @Override
        public ChatOptions getOptions() {
            return ToolCallingChatOptions.builder().build();
        }
    }

    /** Asks for the tools once, then repeats what the last tool said. */
    private static class AsksOnceFor extends Model {

        private final String[] names;

        AsksOnceFor(String... names) {
            this.names = names;
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            if (prompt.getInstructions().getLast() instanceof ToolResponseMessage results) {
                return new ChatResponse(List.of(new Generation(
                        new AssistantMessage(results.getResponses().getLast().responseData()))));
            }
            return calls(names);
        }
    }
}
