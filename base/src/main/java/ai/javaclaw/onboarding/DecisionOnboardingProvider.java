package ai.javaclaw.onboarding;

/**
 * A decision model provider that onboarding offers next to the chat model providers, contributed by
 * the module with the matching {@link ai.javaclaw.llm.DecisionModelFactory}.
 */
public interface DecisionOnboardingProvider {

    /** The {@code agent.llm.decision.provider} value. */
    String getId();

    String getLabel();

    String slogan();

    String defaultModel();

    default boolean requiresApiKey() {
        return false;
    }

    /** What the credentials step calls the key, for example the name of the usual environment variable. */
    default String apiKeyName() {
        return "API key";
    }

    default boolean supportsBaseUrl() {
        return true;
    }
}
