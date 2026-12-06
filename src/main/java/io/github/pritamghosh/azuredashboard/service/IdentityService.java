package io.github.pritamghosh.azuredashboard.service;

import java.util.List;

import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient;
import io.github.pritamghosh.azuredashboard.model.IdentityDto;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
@RequiredArgsConstructor
public class IdentityService {

    private final AzureDevOpsClient azureDevOpsClient;

    @Cacheable(
            cacheNames = "identityById",
            key = "#id.trim().toLowerCase(T(java.util.Locale).ROOT)",
            condition = "#id != null && !#id.isBlank()")
    public Mono<IdentityDto> getIdentityById(String id) {
        return azureDevOpsClient.getAzureIdentityById(id);
    }

    @Cacheable(
            cacheNames = "identitySearch",
            key = "#query == null ? '' : #query.trim().toLowerCase(T(java.util.Locale).ROOT)")
    public Mono<List<IdentityDto>> searchIdentities(String query) {
        return StringUtils.isBlank(query) ? azureDevOpsClient.getMyRecentIdentities() : azureDevOpsClient.searchAzureIdentities(query);
    }
}
