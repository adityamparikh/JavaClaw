package ai.javaclaw.tools;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * {@code agent.approval.screening}: the tools whose calls the decision model may let run without
 * asking.
 *
 * @param tools     their names; empty by default, so every call that would ask does
 * @param threshold how sure the model must be that a call only reads
 */
@ConfigurationProperties(prefix = "agent.approval.screening")
public record ToolScreeningSettings(List<String> tools, Double threshold) {

    public ToolScreeningSettings {
        tools = tools == null ? List.of() : List.copyOf(tools);
        threshold = threshold == null ? 0.98 : threshold;
    }
}
