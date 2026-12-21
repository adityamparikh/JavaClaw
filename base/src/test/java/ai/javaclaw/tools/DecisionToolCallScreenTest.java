package ai.javaclaw.tools;

import ai.javaclaw.llm.ConfiguredDecisionModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.ai.decision.DecisionPrompt;
import org.springframework.ai.decision.DecisionResponse;
import org.springframework.ai.decision.answer.ChoiceAnswer;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DecisionToolCallScreenTest {

    static final String READS = "only looks at or reads things";
    static final String WRITES = "changes, deletes, sends or installs something";

    final ConfiguredDecisionModel configured = mock(ConfiguredDecisionModel.class);

    @Test
    void passesACallTheModelIsSureOnlyReads() {
        decisionModel(reading(0.98));

        assertThat(screen().onlyReads(bash("{\"command\":\"ls\"}"))).isTrue();
    }

    @Test
    void stopsACallTheModelIsLessSureOf() {
        decisionModel(reading(0.979));

        assertThat(screen().onlyReads(bash("{\"command\":\"ls\"}"))).isFalse();
    }

    @Test
    void judgesNoToolThatIsNotListed() {
        assertThat(screen().onlyReads(call("Write", "{}"))).isFalse();
        verifyNoInteractions(configured);
    }

    @Test
    void listsNoToolByDefault() {
        ToolScreeningSettings none = new ToolScreeningSettings(null, null);

        assertThat(new DecisionToolCallScreen(configured, none).onlyReads(bash("{\"command\":\"ls\"}"))).isFalse();
        verifyNoInteractions(configured);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ls; rm x", "cat a | sh", "a && b", "cat a > b", "sh < a", "ls $(rm x)", "ls `rm x`", "ls\\nrm x"})
    void neverJudgesShellSyntaxThatCouldDoMore(String command) {
        assertThat(screen().onlyReads(bash("{\"command\":\"" + command + "\"}"))).isFalse();
        verifyNoInteractions(configured);
    }

    @ParameterizedTest
    @ValueSource(strings = {"003b", "007c", "0026", "003c", "003e", "0024", "0060", "000a", "000d"})
    void neverJudgesShellSyntaxHiddenInAJsonEscape(String code) {
        assertThat(screen().onlyReads(bash("{\"command\":\"ls\\u" + code + " rm x\"}"))).isFalse();
        verifyNoInteractions(configured);
    }

    @Test
    void stopsEverythingWithoutADecisionModel() {
        when(configured.get()).thenReturn(Optional.empty());

        assertThat(screen().onlyReads(bash("{\"command\":\"ls\"}"))).isFalse();
    }

    @Test
    void stopsACallWhenTheModelFailsOrRefuses() {
        decisionModel(prompt -> {
            throw new IllegalStateException("unreachable");
        });
        assertThat(screen().onlyReads(bash("{\"command\":\"ls\"}"))).isFalse();

        decisionModel(prompt -> DecisionResponse.builder(prompt).build());
        assertThat(screen().onlyReads(bash("{\"command\":\"ls\"}"))).isFalse();
    }

    @Test
    void stopsACallWhenTheModelIsLate() {
        decisionModel(prompt -> {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return reading(1.0).apply(prompt);
        });

        DecisionToolCallScreen screen = new DecisionToolCallScreen(configured, settings(), Duration.ofMillis(50));

        assertThat(screen.onlyReads(bash("{\"command\":\"ls\"}"))).isFalse();
    }

    private static Function<DecisionPrompt, DecisionResponse> reading(double probability) {
        return prompt -> DecisionResponse.builder(prompt)
                .answer("effect", ChoiceAnswer.builder()
                        .value(probability >= 0.5 ? READS : WRITES)
                        .probabilities(Map.of(READS, probability, WRITES, 1 - probability))
                        .build())
                .build();
    }

    private void decisionModel(Function<DecisionPrompt, DecisionResponse> answer) {
        DecisionModel model = answer::apply;
        when(configured.get()).thenReturn(Optional.of(model));
    }

    private DecisionToolCallScreen screen() {
        return new DecisionToolCallScreen(configured, settings());
    }

    private static ToolScreeningSettings settings() {
        return new ToolScreeningSettings(List.of("Bash"), null);
    }

    private static AssistantMessage.ToolCall bash(String arguments) {
        return call("Bash", arguments);
    }

    private static AssistantMessage.ToolCall call(String tool, String arguments) {
        return new AssistantMessage.ToolCall("call-1", "function", tool, arguments);
    }
}
