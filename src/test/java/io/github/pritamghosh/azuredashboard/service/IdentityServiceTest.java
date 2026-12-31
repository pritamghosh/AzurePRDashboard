package io.github.pritamghosh.azuredashboard.service;

import java.util.List;

import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient;
import io.github.pritamghosh.azuredashboard.config.IdentityCacheConfiguration;
import io.github.pritamghosh.azuredashboard.model.IdentityDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.CacheManager;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringJUnitConfig(classes = {IdentityService.class, IdentityCacheConfiguration.class})
class IdentityServiceTest {

    @MockitoBean
    private AzureDevOpsClient azureDevOpsClient;

    @Autowired
    private IdentityService identityService;

    @Autowired
    private CacheManager cacheManager;

    @BeforeEach
    void clearCache() {
        reset(azureDevOpsClient);
        cacheManager.getCache("identityById").clear();
        cacheManager.getCache("identitySearch").clear();
    }

    @Test
    void cachesIdentityByCaseInsensitiveId() {
        IdentityDto identity = new IdentityDto("user-id", "User", "user@example.com", null, null, true);
        when(azureDevOpsClient.getAzureIdentityById("user-id")).thenReturn(Mono.just(identity));

        StepVerifier.create(identityService.getIdentityById("user-id"))
                .expectNext(identity)
                .verifyComplete();
        StepVerifier.create(identityService.getIdentityById("USER-ID"))
                .expectNext(identity)
                .verifyComplete();

        verify(azureDevOpsClient, times(1)).getAzureIdentityById("user-id");
    }

    @Test
    void doesNotCacheLookupErrors() {
        IdentityDto identity = new IdentityDto("user-id", "User", "user@example.com", null, null, true);
        when(azureDevOpsClient.getAzureIdentityById("user-id"))
                .thenReturn(Mono.error(new IllegalStateException("Azure lookup failed")))
                .thenReturn(Mono.just(identity));

        StepVerifier.create(identityService.getIdentityById("user-id"))
                .expectErrorMessage("Azure lookup failed")
                .verify();
        StepVerifier.create(identityService.getIdentityById("user-id"))
                .expectNext(identity)
                .verifyComplete();

        verify(azureDevOpsClient, times(2)).getAzureIdentityById("user-id");
    }

    @Test
    void cachesSearchResultsByNormalizedQuery() {
        IdentityDto identity = new IdentityDto("user-id", "User", "user@example.com", null, null, true);
        when(azureDevOpsClient.searchAzureIdentities("User"))
                .thenReturn(Mono.just(List.of(identity)));

        StepVerifier.create(identityService.searchIdentities("User"))
                .expectNext(List.of(identity))
                .verifyComplete();
        StepVerifier.create(identityService.searchIdentities(" user "))
                .expectNext(List.of(identity))
                .verifyComplete();

        verify(azureDevOpsClient, times(1)).searchAzureIdentities("User");
    }
}
