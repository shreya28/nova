package app.nova.intelligence.infrastructure.ai;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AiProperties.class)
public class AiConfig {

    /** Cloud providers in the configured order. Unknown names are ignored; providers without a key report configured() = false. */
    @Bean
    CloudProviders cloudProviders(AiProperties props, JsonMapper json) {
        List<ChatProvider> list = new ArrayList<>();
        for (String id : props.cloudOrder()) {
            AiProperties.Provider p = props.providers().get(id);
            if (p == null) continue;
            switch (id) {
                case "groq" -> list.add(new OpenAiCompatibleProvider("groq", "Groq", p, props.cloudTimeout(), json));
                case "openrouter" -> list.add(new OpenAiCompatibleProvider("openrouter", "OpenRouter", p, props.cloudTimeout(), json));
                case "gemini" -> list.add(new GeminiProvider(p, props.cloudTimeout(), json));
                default -> { }
            }
        }
        return new CloudProviders(List.copyOf(list));
    }

    public record CloudProviders(List<ChatProvider> inOrder) {}
}
