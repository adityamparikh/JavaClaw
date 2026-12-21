package ai.javaclaw.tasks;

import ai.javaclaw.agent.ChatSessions;
import ai.javaclaw.agent.ConversationKey;
import ai.javaclaw.agent.SessionChannel;
import ai.javaclaw.agent.SessionKind;
import ai.javaclaw.agent.ToolApprovals;
import ai.javaclaw.llm.ConfiguredDecisionModel;
import ai.javaclaw.tasks.TaskHandler.TaskResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.ai.decision.question.YesNoQuestion;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Whether a recurring task's result is routine enough not to message the owner about it. Anything
 * but a confident answer of the decision model says no, so the owner is notified as without one.
 */
@Component
public class RecurringNotificationFilter {

    private static final Logger log = LoggerFactory.getLogger(RecurringNotificationFilter.class);

    private static final String QUESTION = "Is this a routine result with nothing to report?";

    private final ConfiguredDecisionModel decisionModel;
    private final RecurringNotificationSettings settings;
    private final ChatSessions chatSessions;
    private final ToolApprovals approvals;
    private final Duration wait;

    @Autowired
    public RecurringNotificationFilter(ConfiguredDecisionModel decisionModel, RecurringNotificationSettings settings,
                                       ChatSessions chatSessions, ToolApprovals approvals) {
        this(decisionModel, settings, chatSessions, approvals, Duration.ofSeconds(15));
    }

    RecurringNotificationFilter(ConfiguredDecisionModel decisionModel, RecurringNotificationSettings settings,
                                ChatSessions chatSessions, ToolApprovals approvals, Duration wait) {
        this.decisionModel = decisionModel;
        this.settings = settings;
        this.chatSessions = chatSessions;
        this.approvals = approvals;
        this.wait = wait;
    }

    boolean isRoutine(Task task, TaskResult result) {
        if (!settings.quietTasks().contains(task.getName()) || result.newStatus() != Task.Status.completed) {
            return false;
        }
        DecisionModel model = decisionModel.get().orElse(null);
        if (model == null) {
            return false;
        }
        try {
            // A run that could not do something it wanted to is never routine, whatever it reports
            String sessionId = chatSessions.active(ConversationKey.task(task.getId()), SessionKind.TASK, SessionChannel.INTERNAL);
            if (approvals.takeBlocked(sessionId)) {
                return false;
            }
            double probability = CompletableFuture
                    .supplyAsync(() -> ask(model, task, result), Thread::startVirtualThread)
                    .orTimeout(wait.toMillis(), TimeUnit.MILLISECONDS)
                    .join();
            boolean routine = probability >= settings.routineThreshold();
            if (routine) {
                log.info("Not notifying about task '{}': probability that the result is routine is {}", task.getName(), probability);
            }
            return routine;
        } catch (RuntimeException e) {
            log.warn("Could not decide whether task '{}' is worth a notification; notifying: {}", task.getName(), e.getMessage());
            return false;
        }
    }

    private static double ask(DecisionModel model, Task task, TaskResult result) {
        String input = "Task: %s\nResult: %s".formatted(task.getDescription(), result.feedback());
        return model.call(input, Map.of("routine", YesNoQuestion.of(QUESTION)))
                .getYesNo("routine")
                .getProbability();
    }
}
