/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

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

    /**
     * Returns the authenticated Azure DevOps user's ID.
     *
     * @return a publisher emitting the user ID
     */
    public Mono<String> getUserId() {
        return resolve().map(Identity::userId);
    }

    /**
     * Returns the authenticated Azure DevOps user's display name.
     *
     * @return a publisher emitting the display name
     */
    public Mono<String> getDisplayName() {
        return resolve().map(Identity::displayName);
    }

    /**
     * Returns the authenticated user's identity fields for the dashboard API.
     *
     * @return a publisher emitting the user DTO
     */
    public Mono<UserDto> getUserInfo() {
        return resolve().map(id -> new UserDto(
                id.userId(),
                id.displayName(),
                id.imageUrl()));
    }

    /**
     * Returns the GUID of the configured Azure DevOps project.
     *
     * @return a publisher emitting the project ID
     */
    public Mono<String> getProjectId() {
        return resolve().map(Identity::projectId);
    }

    /**
     * Clears the cached identity so the next lookup resolves it again.
     */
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
                                    "https://dev.azure.com/%s/_apis/GraphProfile/MemberAvatars/%s".formatted(props.getOrganization(),
                                                                                                             user.getSubjectDescriptor()),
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
