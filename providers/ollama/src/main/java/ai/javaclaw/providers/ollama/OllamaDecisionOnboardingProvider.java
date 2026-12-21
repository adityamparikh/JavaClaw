package ai.javaclaw.providers.ollama;

import ai.javaclaw.onboarding.DecisionOnboardingProvider;

public class OllamaDecisionOnboardingProvider implements DecisionOnboardingProvider {

    @Override
    public String getId() {
        return "ollama";
    }

    @Override
    public String getLabel() {
        return "Ollama";
    }

    @Override
    public String slogan() {
        return "Runs on your machine. No API key required.";
    }

    @Override
    public String defaultModel() {
        return "d1-omni:600m";
    }
}
