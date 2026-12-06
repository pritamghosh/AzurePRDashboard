/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.controller;

import io.github.pritamghosh.azuredashboard.config.DashboardUiProperties;
import io.github.pritamghosh.azuredashboard.model.UiConfigDto;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * Exposes feature-toggle configuration consumed by the dashboard UI.
 */
@RestController
@RequestMapping("/api")
@CrossOrigin(origins = {"http://localhost:5173", "http://localhost:3000"})
@RequiredArgsConstructor
public class UiConfigController {

    private final DashboardUiProperties properties;

    /**
     * Returns whether optional dashboard sections are enabled.
     *
     * @return the current UI feature configuration
     */
    @GetMapping("/ui-config")
    public Mono<UiConfigDto> getUiConfig() {
        return Mono.just(new UiConfigDto(
                properties.isRepositoryGroupsEnabled(),
                properties.isCompletedPullRequestsEnabled()));
    }
}
