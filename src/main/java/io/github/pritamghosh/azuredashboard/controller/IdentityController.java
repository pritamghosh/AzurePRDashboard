/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.controller;

import io.github.pritamghosh.azuredashboard.model.IdentityDto;
import io.github.pritamghosh.azuredashboard.service.IdentityService;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

/**
 * Exposes Azure DevOps identity lookup endpoints for the dashboard.
 */
@RestController
@RequestMapping("/api/identities")
@CrossOrigin(origins = {"http://localhost:5173", "http://localhost:3000"})
@RequiredArgsConstructor
public class IdentityController {

    private final IdentityService identityService;

    /**
     * Returns an identity by its Azure DevOps ID.
     *
     * @param id Azure DevOps identity ID
     * @return the matching identity, or HTTP 404 when no match exists
     */
    @GetMapping("/{id}")
    public Mono<IdentityDto> getIdentityById(@PathVariable String id) {
        return identityService.getIdentityById(id)
                .switchIfEmpty(Mono.error(
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Identity was not found")));
    }

    /**
     * Searches Azure DevOps identities, or returns recent identities for a blank query.
     *
     * @param query identity search text
     * @return matching identities
     */
    @GetMapping("/search")
    public Mono<List<IdentityDto>> searchIdentities(@RequestParam(defaultValue = "") String query) {
        return identityService.searchIdentities(query);
    }
}
