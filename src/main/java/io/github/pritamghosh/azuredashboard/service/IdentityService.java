/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.service;

import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient;
import io.github.pritamghosh.azuredashboard.model.IdentityDto;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Provides cached Azure DevOps identity lookups for the dashboard.
 */
@Service
@RequiredArgsConstructor
public class IdentityService {

    private final AzureDevOpsClient azureDevOpsClient;

    /**
     * Finds an identity by ID, using a normalized ID as the cache key.
     *
     * @param id Azure DevOps identity ID
     * @return the matching identity, or an empty publisher when none is found
     */
    @Cacheable(
            cacheNames = "identityById",
            key = "#id.trim().toLowerCase(T(java.util.Locale).ROOT)",
            condition = "#id != null && !#id.isBlank()")
    public Mono<IdentityDto> getIdentityById(String id) {
        return azureDevOpsClient.getAzureIdentityById(id);
    }

    /**
     * Searches identities or lists recent identities when the query is blank.
     *
     * @param query search text
     * @return the matching or recent identities
     */
    @Cacheable(
            cacheNames = "identitySearch",
            key = "#query == null ? '' : #query.trim().toLowerCase(T(java.util.Locale).ROOT)")
    public Mono<List<IdentityDto>> searchIdentities(String query) {
        return StringUtils.isBlank(query) ? azureDevOpsClient.getMyRecentIdentities() : azureDevOpsClient.searchAzureIdentities(query);
    }
}
