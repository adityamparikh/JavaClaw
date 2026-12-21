package ai.javaclaw.tools;

import ai.javaclaw.llm.ConfiguredDecisionModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.decision.DecisionModel;
import org.springframework.ai.decision.question.ChoiceQuestion;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Screens the calls of the tools in {@link ToolScreeningSettings} with the decision model. It is a
 * convenience, not a security boundary: a model can be wrong, and the arguments it judges are
 * written by another model that may have read hostile text. Anything but a confident answer says no,
 * and so does code alone for arguments that could chain, pipe, redirect or substitute commands.
 */
@Component
public class DecisionToolCallScreen implements ToolCallScreen {

    private static final Logger log = LoggerFactory.getLogger(DecisionToolCallScreen.class);

    private static final String READS = "only looks at or reads things";
    private static final ChoiceQuestion QUESTION =
            ChoiceQuestion.of("What does this command do?", READS, "changes, deletes, sends or installs something");
    /**
     * Shell syntax that runs a second command or writes a file. The backslash stands for every JSON
     * escape, which the tool decodes and this check would not: {@code \u005cu003b} is a semicolon.
     */
    private static final List<String> NEVER_SCREENED = List.of(";", "|", "&", "<", ">", "`", "$", "\n", "\r", "\\");

    private final ConfiguredDecisionModel decisionModel;
    private final ToolScreeningSettings settings;
    private final Duration wait;

    @Autowired
    public DecisionToolCallScreen(ConfiguredDecisionModel decisionModel, ToolScreeningSettings settings) {
        this(decisionModel, settings, Duration.ofSeconds(10));
    }

    DecisionToolCallScreen(ConfiguredDecisionModel decisionModel, ToolScreeningSettings settings, Duration wait) {
        this.decisionModel = decisionModel;
        this.settings = settings;
        this.wait = wait;
    }

    @Override
    public boolean onlyReads(AssistantMessage.ToolCall call) {
        if (!settings.tools().contains(call.name()) || NEVER_SCREENED.stream().anyMatch(call.arguments()::contains)) {
            return false;
        }
        DecisionModel model = decisionModel.get().orElse(null);
        if (model == null) {
            return false;
        }
        try {
            String input = "The assistant wants to call the tool %s with: %s".formatted(call.name(), call.arguments());
            Double reads = CompletableFuture
                    .supplyAsync(() -> model.call(input, Map.of("effect", QUESTION)).getChoice("effect"),
                            Thread::startVirtualThread)
                    .orTimeout(wait.toMillis(), TimeUnit.MILLISECONDS)
                    .join()
                    .getProbabilities()
                    .get(READS);
            return reads != null && reads >= settings.threshold();
        } catch (RuntimeException e) {
            // Never the message: it may repeat the arguments
            log.warn("Could not screen a call of tool {}; asking: {}", call.name(), e.getClass().getSimpleName());
            return false;
        }
    }
}
