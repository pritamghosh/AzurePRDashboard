package io.github.pritamghosh.azuredashboard.context;

import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient;
import io.github.pritamghosh.azuredashboard.client.model.ConnectionData;
import io.github.pritamghosh.azuredashboard.config.AzureDevOpsProperties;
import io.github.pritamghosh.azuredashboard.model.UserDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Resolves and caches the current Azure DevOps identity and project ID reactively.
 * Call {@link #invalidate()} to force a re-fetch after a PAT rotation.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CurrentUserContext {

    private final AzureDevOpsClient client;
    private final AzureDevOpsProperties props;
    private Mono<Identity> identity;

    public Mono<String> getUserId() {
        return resolve().map(Identity::userId);
    }

    public Mono<String> getDisplayName() {
        return resolve().map(Identity::displayName);
    }

    public Mono<UserDto> getUserInfo() {
        return resolve().map(id -> new UserDto(
                id.userId(),
                id.displayName(),
                id.imageUrl()));
    }

    public Mono<String> getProjectId() {
        return resolve().map(Identity::projectId);
    }

    public synchronized void invalidate() {
        log.info("CurrentUserContext invalidated — will re-fetch on next request.");
        identity = null;
    }

    private Mono<Identity> resolve() {
        Mono<Identity> cached;
        synchronized (this) {
            if (identity == null) {
                log.info("Resolving Azure DevOps user identity and project ID…");
                identity = Mono.zip(client.getCurrentUser(), client.getProjectId())
                        .map(result -> {
                            ConnectionData.AuthenticatedUser user = result.getT1();
                            Identity resolved = new Identity(
                                    user.getId(),
                                    user.getProviderDisplayName(),
                                    "https://dev.azure.com/%s/_apis/GraphProfile/MemberAvatars/%s".formatted(props.getOrganization(), user.getSubjectDescriptor()),
                                    result.getT2());
                            log.info("Resolved: {} ({}) — projectId={}",
                                    resolved.displayName(), resolved.userId(), resolved.projectId());
                            return resolved;
                        })
                        .cache();
            }
            cached = identity;
        }
        return cached.doOnError(_ -> {
            synchronized (this) {
                if (identity == cached) {
                    identity = null;
                }
            }
        });
    }

    private record Identity(String userId, String displayName, String imageUrl, String projectId) {
    }
}
