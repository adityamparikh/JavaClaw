package ai.javaclaw.onboarding.steps;

import ai.javaclaw.onboarding.DecisionOnboardingProvider;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The optional decision model part of the provider and credentials steps, saved under
 * {@code agent.llm.decision}. In the session, an empty provider means "none" and a missing one means
 * the choice was never submitted, which leaves the configuration alone.
 */
@Component
public class DecisionModelOnboarding {

    static final String SESSION_PROVIDER = "onboarding.decision.provider";
    static final String SESSION_BASE_URL = "onboarding.decision.baseUrl";
    static final String SESSION_API_KEY = "onboarding.decision.apiKey";
    static final String SESSION_MODEL = "onboarding.decision.model";

    private static final String PREFIX = "agent.llm.decision";

    private final List<DecisionOnboardingProvider> providers;
    private final Environment env;

    public DecisionModelOnboarding(List<DecisionOnboardingProvider> providers, Environment env) {
        this.providers = providers;
        this.env = env;
    }

    void prepareProviderChoice(Map<String, Object> session, Map<String, Object> model) {
        model.put("decisionProviders", providers);
        model.put("selectedDecisionProvider",
                session.getOrDefault(SESSION_PROVIDER, env.getProperty(PREFIX + ".provider", "")));
    }

    void chooseProvider(Map<String, String> formParams, Map<String, Object> session) {
        String choice = formParams.get("decisionProvider");
        if (choice == null) {
            return;
        }
        // Emptied rather than removed: the controller only copies present keys back to the HTTP session
        if (!choice.equals(session.get(SESSION_PROVIDER))) {
            session.computeIfPresent(SESSION_BASE_URL, (key, value) -> "");
            session.computeIfPresent(SESSION_API_KEY, (key, value) -> "");
            session.computeIfPresent(SESSION_MODEL, (key, value) -> "");
        }
        session.put(SESSION_PROVIDER, choice);
    }

    void prepareCredentials(Map<String, Object> session, Map<String, Object> model) {
        chosen(session).ifPresent(provider -> {
            // Saved values only prefill the form when they belong to the chosen provider
            boolean configured = provider.getId().equals(env.getProperty(PREFIX + ".provider"));
            model.put("decisionProviderLabel", provider.getLabel());
            model.put("decisionRequiresApiKey", provider.requiresApiKey());
            model.put("decisionApiKeyName", provider.apiKeyName());
            model.put("decisionSupportsBaseUrl", provider.supportsBaseUrl());
            model.put("decisionBaseUrl", value(session, SESSION_BASE_URL, configured ? ".base-url" : null, ""));
            model.put("decisionApiKey", value(session, SESSION_API_KEY, configured ? ".api-key" : null, ""));
            model.put("decisionModel",
                    value(session, SESSION_MODEL, configured ? ".model" : null, provider.defaultModel()));
        });
    }

    /** @return what is wrong with the submitted credentials, or empty once they are in the session */
    Optional<String> submitCredentials(Map<String, String> formParams, Map<String, Object> session) {
        Optional<DecisionOnboardingProvider> chosen = chosen(session);
        if (chosen.isEmpty()) {
            return Optional.empty();
        }
        DecisionOnboardingProvider provider = chosen.get();
        String apiKey = formParams.getOrDefault("decisionApiKey", "").trim();
        if (provider.requiresApiKey() && apiKey.isEmpty()) {
            return Optional.of("Enter the " + provider.apiKeyName() + " for the decision model to continue.");
        }
        session.put(SESSION_BASE_URL,
                provider.supportsBaseUrl() ? formParams.getOrDefault("decisionBaseUrl", "").trim() : "");
        session.put(SESSION_API_KEY, apiKey);
        session.put(SESSION_MODEL, formParams.getOrDefault("decisionModel", "").trim());
        return Optional.empty();
    }

    /** Adds the choice to {@code props}, where a null value removes its key. */
    void addConfiguration(Map<String, Object> session, Map<String, Object> props) {
        String choice = (String) session.get(SESSION_PROVIDER);
        if (choice == null) {
            return;
        }
        if (choice.isEmpty()) {
            // A provider onboarding does not offer was written by hand and never shown, so it stays
            String configured = env.getProperty(PREFIX + ".provider");
            if (configured != null && offered(configured).isPresent()) {
                props.put(PREFIX, null);
            }
            return;
        }
        props.put(PREFIX + ".provider", choice);
        props.put(PREFIX + ".base-url", textOrNull(session.get(SESSION_BASE_URL)));
        props.put(PREFIX + ".api-key", textOrNull(session.get(SESSION_API_KEY)));
        props.put(PREFIX + ".model", textOrNull(session.get(SESSION_MODEL)));
    }

    private Optional<DecisionOnboardingProvider> chosen(Map<String, Object> session) {
        Object choice = session.getOrDefault(SESSION_PROVIDER, "");
        return offered((String) choice);
    }

    private Optional<DecisionOnboardingProvider> offered(String id) {
        return providers.stream().filter(provider -> provider.getId().equalsIgnoreCase(id)).findFirst();
    }

    private Object value(Map<String, Object> session, String sessionKey, String savedKey, String fallback) {
        Object submitted = session.get(sessionKey);
        if (submitted != null && StringUtils.hasText(submitted.toString())) {
            return submitted;
        }
        return savedKey == null ? fallback : env.getProperty(PREFIX + savedKey, fallback);
    }

    private static Object textOrNull(Object value) {
        return value != null && StringUtils.hasText(value.toString()) ? value : null;
    }
}
