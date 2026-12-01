package com.intellicart.assistant;

import com.intellicart.assistant.AssistantIntents.Intent;
import java.util.Locale;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("postgres")
public class AssistantProvider {
    private final OpenAiIntentExtractor openAi;
    private final OllamaIntentExtractor ollama;
    private final String preference;

    AssistantProvider(OpenAiIntentExtractor openAi, OllamaIntentExtractor ollama,
            @Value("${INTELLICART_ASSISTANT_PROVIDER:openai}") String preference) {
        this.openAi = openAi;
        this.ollama = ollama;
        this.preference = preference.strip().toLowerCase(Locale.ROOT);
        if (!java.util.Set.of("openai", "ollama", "rules").contains(this.preference)) {
            throw new IllegalArgumentException("Choose openai, ollama or rules for INTELLICART_ASSISTANT_PROVIDER.");
        }
    }

    public String name() {
        return switch (preference) {
            case "openai" -> openAi.available() ? preference : null;
            case "ollama" -> ollama.available() ? preference : null;
            default -> null;
        };
    }

    public Optional<Intent> extract(String message) {
        return switch (preference) {
            case "openai" -> openAi.extract(message);
            case "ollama" -> ollama.extract(message);
            default -> Optional.empty();
        };
    }
}
