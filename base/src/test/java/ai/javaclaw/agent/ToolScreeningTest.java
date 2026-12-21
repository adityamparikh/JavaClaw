package ai.javaclaw.agent;

import ai.javaclaw.ApprovingAgents;
import ai.javaclaw.tools.ToolApprovalSettings;
import ai.javaclaw.tools.ToolCallScreen;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springaicommunity.session.turn.TurnService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import reactor.core.publisher.Flux;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Screening on the main agent wired as the application wires it, with the model and the screen faked. */
@ExtendWith(OutputCaptureExtension.class)
class ToolScreeningTest {

    static final ConversationKey WEB = ConversationKey.web();
    static final ToolApprovalSettings ASK = ToolApprovalSettings.askForEveryTool();

    final TestSessionStore store = new TestSessionStore();
    final TurnService turns = new TurnService(store.service);
    final Tools tools = new Tools();
    final List<AgentEvent> events = new ArrayList<>();
    final AtomicInteger screened = new AtomicInteger();
    /** Passes the weather tool only. */
    final ToolCallScreen weatherOnlyReads = call -> {
        screened.incrementAndGet();
        return call.name().equals("weather");
    };

    @Test
    void aCallScreenedAsReadingRunsWithoutAsking(CapturedOutput output) {
        String sessionId = ask(new ToolThenAnswerModel("weather", "{\"city\":\"Paris\"}"), ASK);

        assertThat(tools.weatherRuns).hasValue(1);
        assertThat(turns.status(sessionId).isParked()).isFalse();
        assertThat(output).contains("toolCall=call-1 tool=weather outcome=allowed_by_decision");
    }

    @Test
    void aDeniedToolIsNotScreened() {
        ask(new ToolThenAnswerModel("weather", "{\"city\":\"Paris\"}"),
                new ToolApprovalSettings(List.of(), List.of("weather")));

        assertThat(tools.weatherRuns).hasValue(0);
        assertThat(screened).hasValue(0);
    }

    @Test
    void nothingIsScreenedWhereNobodyCanBeAsked() {
        ToolThenAnswerModel model = new ToolThenAnswerModel("weather", "{\"city\":\"Paris\"}");

        agent(model, ASK).respondTo(AgentRequest.chat(ConversationKey.telegram(42, null), SessionChannel.TELEGRAM, "Weather?"));

        assertThat(tools.weatherRuns).hasValue(0);
        assertThat(screened).hasValue(0);
    }

    @Test
    void aBatchThatWaitsResumesAfterARestartWithoutScreeningAgain() {
        String sessionId = ask(new TwoCallsModel(), ASK);
        assertThat(turns.status(sessionId).isParked()).isTrue();
        assertThat(tools.weatherRuns).hasValue(0);
        int screenedBefore = screened.get();

        // A new agent over the same session log stands for the application after a restart
        agent(new TwoCallsModel(), ASK).decide(WEB, sessionId, "call-b", ToolDecision.ALLOW, false, events::add);

        assertThat(tools.weatherRuns).hasValue(1);
        assertThat(tools.forecastRuns).hasValue(1);
        assertThat(screened).hasValue(screenedBefore);
        assertThat(turns.status(sessionId).isParked()).isFalse();
    }

    private String ask(ChatModel model, ToolApprovalSettings settings) {
        String sessionId = store.chatSessions.create(WEB, SessionKind.CHAT, SessionChannel.WEB, "Weather");
        agent(model, settings).respondTo(AgentRequest.chat(WEB, sessionId, SessionChannel.WEB, "Weather in Paris?").askingTheOwner(),
                events::add);
        return sessionId;
    }

    private DefaultAgent agent(ChatModel model, ToolApprovalSettings settings) {
        return ApprovingAgents.screeningAgent(model, store.service, store.chatSessions, settings, weatherOnlyReads, tools);
    }

    static class Tools {
        final AtomicInteger weatherRuns = new AtomicInteger();
        final AtomicInteger forecastRuns = new AtomicInteger();

        @Tool(description = "Current weather for a city")
        String weather(String city) {
            weatherRuns.incrementAndGet();
            return "sunny";
        }

        @Tool(description = "Tomorrow's weather for a city")
        String forecast(String city) {
            forecastRuns.incrementAndGet();
            return "rainy";
        }
    }

    /** One reply with a call the screen passes and one that asks. */
    static class TwoCallsModel implements ChatModel {

        @Override
        public ChatResponse call(Prompt prompt) {
            if (prompt.getInstructions().getLast() instanceof ToolResponseMessage) {
                return new ChatResponse(List.of(new Generation(new AssistantMessage("Done"))));
            }
            AssistantMessage calls = AssistantMessage.builder()
                    .content("")
                    .toolCalls(List.of(
                            new AssistantMessage.ToolCall("call-a", "function", "weather", "{\"city\":\"Paris\"}"),
                            new AssistantMessage.ToolCall("call-b", "function", "forecast", "{\"city\":\"Rome\"}")))
                    .build();
            return new ChatResponse(List.of(new Generation(calls)));
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(call(prompt));
        }

        @Override
        public ChatOptions getOptions() {
            return ToolCallingChatOptions.builder().build();
        }
    }
}
