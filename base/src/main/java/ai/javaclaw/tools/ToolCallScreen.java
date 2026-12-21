package ai.javaclaw.tools;

import org.springframework.ai.chat.messages.AssistantMessage;

/** Judges a call that would ask the owner; only a confident "it just reads" lets it run unasked. */
@FunctionalInterface
public interface ToolCallScreen {

    /** Screens nothing: every such call asks. */
    ToolCallScreen NONE = _ -> false;

    boolean onlyReads(AssistantMessage.ToolCall call);
}
