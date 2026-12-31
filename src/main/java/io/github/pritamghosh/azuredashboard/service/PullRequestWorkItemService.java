/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.service;

import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient;
import io.github.pritamghosh.azuredashboard.model.WorkItemDto;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Business logic for work items linked to pull requests.
 */
@Service
@RequiredArgsConstructor
public class PullRequestWorkItemService {

    private final AzureDevOpsClient client;

    /**
     * Returns work items linked to the given pull request with title, type and state.
     * The PR is fetched first to obtain the repository ID required by the API.
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @return linked work items
     */
    public Mono<List<WorkItemDto>> getWorkItemsByPullRequestId(int pullRequestId) {
        return client.getPullRequestById(pullRequestId)
                .flatMap(pr -> {
                    String repositoryId = pr.getRepository() != null ? pr.getRepository().getId() : null;
                    if (repositoryId == null) {
                        return Mono.just(List.<WorkItemDto>of());
                    }
                    return client.getWorkItemsByPullRequestId(repositoryId, pullRequestId);
                })
                .onErrorReturn(List.of());
    }
}
