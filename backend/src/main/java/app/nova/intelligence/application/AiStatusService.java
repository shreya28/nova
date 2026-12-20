package app.nova.intelligence.application;

import app.nova.identity.application.UserService;
import app.nova.intelligence.infrastructure.ai.AiConfig.CloudProviders;
import app.nova.intelligence.infrastructure.ai.OllamaClient;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** What AI is available, for the settings page and the assistant header. Never exposes keys. */
@Service
public class AiStatusService {

    private final OllamaClient local;
    private final CloudProviders cloud;
    private final UserService users;

    public AiStatusService(OllamaClient local, CloudProviders cloud, UserService users) {
        this.local = local;
        this.cloud = cloud;
        this.users = users;
    }

    public record Local(boolean reachable, String chatModel, boolean chatModelInstalled, String embeddingModel, boolean embeddingModelInstalled) {}

    public record Cloud(String id, String name, String model, boolean configured) {}

    public record Status(Local local, List<Cloud> cloud, boolean localOnly) {}

    public Status status(UUID userId) {
        var found = local.installedModels();
        boolean reachable = found.isPresent();
        List<String> installed = found.orElse(List.of());
        var l = new Local(reachable, local.model(), has(installed, local.model()), local.embeddingModel(), has(installed, local.embeddingModel()));
        List<Cloud> c = cloud.inOrder().stream().map(p -> new Cloud(p.id(), p.displayName(), p.model(), p.configured())).toList();
        return new Status(l, c, users.isAiLocalOnly(userId));
    }

    private static boolean has(List<String> installed, String model) {
        if (model == null) return false;
        String m = model.contains(":") ? model : model + ":latest";
        return installed.contains(model) || installed.contains(m);
    }
}
