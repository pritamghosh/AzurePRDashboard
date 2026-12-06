/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.config;

import java.time.Duration;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.support.CompositeCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configures bounded Caffeine caches for Azure DevOps identity lookups.
 */
@Configuration
@EnableCaching
public class IdentityCacheConfiguration {

    /**
     * Creates the cache manager with separate expiration policies for identity lookups.
     *
     * @return the configured cache manager
     */
    @Bean
    public CacheManager cacheManager() {
        CompositeCacheManager cacheManager = new CompositeCacheManager(
                caffeineCacheManager("identityById", Duration.ofMinutes(10)),
                caffeineCacheManager("identitySearch", Duration.ofMinutes(1)));
        cacheManager.setFallbackToNoOpCache(false);
        return cacheManager;
    }

    private CaffeineCacheManager caffeineCacheManager(String cacheName, Duration ttl) {
        CaffeineCacheManager cacheManager = new CaffeineCacheManager(cacheName);
        cacheManager.setCaffeine(Caffeine.newBuilder()
                                         .maximumSize(1_000)
                                         .expireAfterWrite(ttl));
        cacheManager.setAsyncCacheMode(true);
        return cacheManager;
    }
}
