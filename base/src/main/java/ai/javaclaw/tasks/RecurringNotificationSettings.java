package ai.javaclaw.tasks;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * {@code agent.notifications.recurring}: which recurring tasks may keep routine results to themselves.
 *
 * @param quietTasks       names of those tasks; empty by default, so every result is notified. A small
 *                         model cannot be trusted with every task: it takes a reminder for routine
 * @param routineThreshold a result stays quiet only when the probability that it is routine reaches this
 */
@ConfigurationProperties(prefix = "agent.notifications.recurring")
public record RecurringNotificationSettings(List<String> quietTasks, Double routineThreshold) {

    public RecurringNotificationSettings {
        quietTasks = quietTasks == null ? List.of() : List.copyOf(quietTasks);
        routineThreshold = routineThreshold == null ? 0.75 : routineThreshold;
    }
}
