/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.controller;

import io.github.pritamghosh.azuredashboard.model.WorkItemDto;
import io.github.pritamghosh.azuredashboard.service.PullRequestWorkItemService;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * REST controller for work items linked to pull requests.
 */
@RestController
@RequestMapping("/api")
@CrossOrigin(origins = {"http://localhost:5173", "http://localhost:3000"})
@RequiredArgsConstructor
public class PullRequestWorkItemController {

    private final PullRequestWorkItemService pullRequestWorkItemService;

    /**
     * Returns work items linked to a pull request with title, type and state.
     * Fetched lazily by the frontend when the merge-status popover is opened.
     * {@code GET /api/pullrequests/{pullRequestId}/workitems}
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @return linked work items
     */
    @GetMapping("/pullrequests/{pullRequestId}/workitems")
    public Mono<List<WorkItemDto>> getWorkItemsByPullRequestId(
            @PathVariable("pullRequestId") int pullRequestId) {
        return pullRequestWorkItemService.getWorkItemsByPullRequestId(pullRequestId);
    }
}
