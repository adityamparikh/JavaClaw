package ai.javaclaw.tasks;

import ai.javaclaw.agent.ChatSessions;
import ai.javaclaw.agent.ConversationKey;
import ai.javaclaw.agent.SessionChannel;
import ai.javaclaw.agent.SessionKind;
import ai.javaclaw.agent.ToolApprovals;
import ai.javaclaw.llm.ConfiguredDecisionModel;
import ai.javaclaw.tasks.TaskHandler.TaskResult;
import org.junit.jupiter.api.Test;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.ai.decision.DecisionPrompt;
import org.springframework.ai.decision.DecisionResponse;
import org.springframework.ai.decision.answer.YesNoAnswer;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RecurringNotificationFilterTest {

    static final Task TASK = new Task("/w/2026-12-20/0900-backup.md", "backup", Instant.now(), Task.Status.todo, "Run the backup");
    static final TaskResult DONE = new TaskResult(Task.Status.completed, "Backup finished");

    final ConfiguredDecisionModel configured = mock(ConfiguredDecisionModel.class);
    final ChatSessions chatSessions = mock(ChatSessions.class);
    final ToolApprovals approvals = mock(ToolApprovals.class);

    @Test
    void staysQuietWhenTheModelIsSureTheResultIsRoutine() {
        decisionModel(answering(0.75));

        assertThat(filter().isRoutine(TASK, DONE)).isTrue();
    }

    @Test
    void notifiesWhenTheAnswerIsUnclear() {
        decisionModel(answering(0.74));

        assertThat(filter().isRoutine(TASK, DONE)).isFalse();
    }

    @Test
    void judgesNoTaskThatIsNotListed() {
        assertThat(filter(new RecurringNotificationSettings(null, null), Duration.ofSeconds(1)).isRoutine(TASK, DONE)).isFalse();
        assertThat(filter(new RecurringNotificationSettings(List.of("reminder"), null), Duration.ofSeconds(1)).isRoutine(TASK, DONE)).isFalse();
        verifyNoInteractions(configured);
    }

    @Test
    void notifiesWithoutADecisionModel() {
        when(configured.get()).thenReturn(Optional.empty());

        assertThat(filter().isRoutine(TASK, DONE)).isFalse();
    }

    @Test
    void alwaysNotifiesAResultThatWaitsForTheOwner() {
        assertThat(filter().isRoutine(TASK, new TaskResult(Task.Status.awaiting_human_input, "Which disk?"))).isFalse();
        verifyNoInteractions(configured);
    }

    @Test
    void alwaysNotifiesARunWithABlockedToolCall() {
        ConversationKey conversation = ConversationKey.task(TASK.getId());
        when(chatSessions.active(conversation, SessionKind.TASK, SessionChannel.INTERNAL)).thenReturn("s1");
        when(approvals.takeBlocked("s1")).thenReturn(true);
        decisionModel(answering(1.0));

        assertThat(filter().isRoutine(TASK, DONE)).isFalse();
    }

    @Test
    void notifiesWhenTheModelFails() {
        decisionModel(prompt -> {
            throw new IllegalStateException("unreachable");
        });

        assertThat(filter().isRoutine(TASK, DONE)).isFalse();
    }

    @Test
    void notifiesWhenTheModelRefusesTheQuestion() {
        decisionModel(prompt -> DecisionResponse.builder(prompt).build());

        assertThat(filter().isRoutine(TASK, DONE)).isFalse();
    }

    @Test
    void notifiesWhenTheModelIsLate() {
        decisionModel(prompt -> {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return answering(1.0).apply(prompt);
        });

        assertThat(filter(quiet(), Duration.ofMillis(50)).isRoutine(TASK, DONE)).isFalse();
    }

    private static Function<DecisionPrompt, DecisionResponse> answering(double probability) {
        return prompt -> DecisionResponse.builder(prompt)
                .answer("routine", YesNoAnswer.builder().probability(probability).build())
                .build();
    }

    private void decisionModel(Function<DecisionPrompt, DecisionResponse> answer) {
        DecisionModel model = answer::apply;
        when(configured.get()).thenReturn(Optional.of(model));
    }

    private static RecurringNotificationSettings quiet() {
        return new RecurringNotificationSettings(List.of("backup"), null);
    }

    private RecurringNotificationFilter filter() {
        return filter(quiet(), Duration.ofSeconds(5));
    }

    private RecurringNotificationFilter filter(RecurringNotificationSettings settings, Duration wait) {
        return new RecurringNotificationFilter(configured, settings, chatSessions, approvals, wait);
    }
}
