/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.controller;

import io.github.pritamghosh.azuredashboard.config.AzureDevOpsProperties;
import io.github.pritamghosh.azuredashboard.context.CurrentUserContext;
import io.github.pritamghosh.azuredashboard.model.AddPullRequestCommentRequest;
import io.github.pritamghosh.azuredashboard.model.DashboardSummaryDto;
import io.github.pritamghosh.azuredashboard.model.DashboardSummaryRequest;
import io.github.pritamghosh.azuredashboard.model.PolicyEvaluationDto;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentsDto;
import io.github.pritamghosh.azuredashboard.model.PullRequestDto;
import io.github.pritamghosh.azuredashboard.model.PullRequestPage;
import io.github.pritamghosh.azuredashboard.model.PullRequestQuery;
import io.github.pritamghosh.azuredashboard.model.RepositoryGroupSummaryDto;
import io.github.pritamghosh.azuredashboard.model.UpdatePullRequestCommentStatusRequest;
import io.github.pritamghosh.azuredashboard.model.UserDto;
import io.github.pritamghosh.azuredashboard.model.WorkItemDto;
import io.github.pritamghosh.azuredashboard.service.PullRequestService;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

/**
 * REST controller that exposes Azure DevOps pull request data to the React frontend.
 */
@RestController
@RequestMapping("/api")
@CrossOrigin(origins = {"http://localhost:5173", "http://localhost:3000"})
@RequiredArgsConstructor
public class PullRequestController {

    private final PullRequestService pullRequestService;
    private final CurrentUserContext userContext;
    private final AzureDevOpsProperties properties;

    /**
     * Returns the current authenticated user's ID, display name, and image URL.
     * GET /api/user
     *
     * @return the current authenticated user's identity
     */
    @GetMapping("/user")
    public Mono<UserDto> getCurrentUser() {
        return userContext.getUserInfo();
    }

    /**
     * Returns active pull requests created by the authenticated user.
     * {@code GET /api/pullrequests/mine}
     *
     * @return the current user's active pull requests
     */
    @GetMapping("/pullrequests/mine")
    public Mono<List<PullRequestDto>> getMyPullRequests() {
        return pullRequestService.getMyPullRequests();
    }

    /**
     * Returns completed pull requests created by the authenticated user within a lookback period.
     * {@code GET /api/pullrequests/mine/completed?page=1&pageSize=20}
     *
     * @param timeframe optional lookback duration; defaults to the configured period
     * @param page one-based page number
     * @param pageSize maximum number of pull requests in the page
     * @return the requested page of completed pull requests
     */
    @GetMapping("/pullrequests/mine/completed")
    public Mono<PullRequestPage> getMyCompletedPullRequests(
            @RequestParam(required = false) Duration timeframe,
            @RequestParam(defaultValue = "${azure.devops.pr.my.completed.default-page}") Integer page,
            @RequestParam(defaultValue = "${azure.devops.pr.my.completed.default-page-size}") Integer pageSize) {
        if (timeframe != null && (timeframe.isNegative() || timeframe.isZero())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                              "timeframe must be a positive duration such as 30d, 30m, or 2h");
        }
        if (page == null || pageSize == null || page < 1 || pageSize < 1 || pageSize > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                              "page must be at least 1 and pageSize must be between 1 and 100");
        }
        try {
            Instant now = Instant.now();
            Instant completedSince = timeframe == null
                    ? now.atZone(ZoneId.systemDefault())
                    .minus(properties.getPr().getMy().getCompleted().defaultTimeframe())
                    .toInstant()
                    : now.minus(timeframe);
            return pullRequestService.getMyCompletedPullRequests(
                            new PullRequestQuery(completedSince, page, pageSize))
                    .onErrorMap(e -> e instanceof DateTimeException || e instanceof ArithmeticException,
                                e -> new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                                                 "timeframe or pagination is outside the supported range", e));
        } catch (DateTimeException | ArithmeticException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                              "timeframe or pagination is outside the supported range", e);
        }
    }

    /**
     * Returns active pull requests where the authenticated user is a reviewer.
     * {@code GET /api/pullrequests/review}
     *
     * @return active pull requests assigned to the current user for review
     */
    @GetMapping("/pullrequests/review")
    public Mono<List<PullRequestDto>> getReviewPullRequests() {
        return pullRequestService.getReviewPullRequests();
    }

    /**
     * Refreshes a single pull request by ID and returns the updated DTO.
     * Called by the per-row refresh button on the dashboard.
     * {@code GET /api/pullrequests/{id}}
     *
     * @param id Azure DevOps pull request ID
     * @return the refreshed pull request
     */
    @GetMapping("/pullrequests/{id}")
    public Mono<PullRequestDto> refreshPullRequest(@PathVariable int id) {
        return pullRequestService.refreshPullRequest(id);
    }

    /**
     * Returns comment threads, comment details, and thread status counts for a pull request.
     * {@code GET /api/pullrequests/{id}/comments}
     *
     * @param id Azure DevOps pull request ID
     * @return comment threads and status counts
     */
    @GetMapping("/pullrequests/{id}/comments")
    public Mono<PullRequestCommentsDto> getPullRequestComments(@PathVariable int id) {
        return pullRequestService.getPullRequestComments(id);
    }

    /**
     * Adds a reply to an existing comment thread, or creates a new thread when threadId is omitted.
     * {@code POST /api/pullrequests/comments}
     *
     * @param request pull request ID, optional thread ID, and comment content
     * @return a publisher that completes when the comment is created
     */
    @PostMapping("/pullrequests/comments")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> addPullRequestComment(@RequestBody AddPullRequestCommentRequest request) {
        if (request.pullRequestId() < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "pullRequestId must be positive");
        }
        if (request.threadId() != null && request.threadId() < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "threadId must be positive");
        }
        if (StringUtils.isBlank(request.content())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "content must not be blank");
        }
        return pullRequestService.addPullRequestComment(request)
                .onErrorMap(IllegalArgumentException.class,
                            e -> new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e));
    }

    /**
     * Updates a pull request comment thread status.
     * {@code PATCH /api/pullrequests/{pullRequestId}/comments/{threadId}/status}
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param request requested thread status
     * @return a publisher that completes when the status is updated
     */
    @PatchMapping("/pullrequests/{pullRequestId}/comments/{threadId}/status")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> updatePullRequestThreadStatus(
            @PathVariable int pullRequestId,
            @PathVariable int threadId,
            @RequestBody UpdatePullRequestCommentStatusRequest request) {
        if (pullRequestId < 1 || threadId < 1) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "pullRequestId and threadId must be positive");
        }
        if (request.status() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "status must be provided");
        }
        return pullRequestService.updatePullRequestThreadStatus(pullRequestId, threadId, request.status());
    }

    /**
     * Returns work items linked to a pull request with title, type and state.
     * Fetched lazily by the frontend when the merge-status popover is opened.
     * {@code GET /api/pullrequests/{id}/workitems}
     *
     * @param id Azure DevOps pull request ID
     * @return linked work items
     */
    @GetMapping("/pullrequests/{id}/workitems")
    public Mono<List<WorkItemDto>> getWorkItems(@PathVariable int id) {
        return pullRequestService.getWorkItems(id);
    }

    /**
     * Returns branch policy evaluation results for a pull request.
     * Policies with status "notApplicable" are filtered out server-side.
     * {@code GET /api/pullrequests/{id}/policy-evaluations}
     *
     * @param id Azure DevOps pull request ID
     * @return applicable branch policy evaluations
     */
    @GetMapping("/pullrequests/{id}/policy-evaluations")
    public Mono<List<PolicyEvaluationDto>> getPolicyEvaluations(@PathVariable int id) {
        return pullRequestService.getPolicyEvaluations(id);
    }

    /**
     * Returns dashboard summary: PR counts + last refresh timestamp.
     * {@code GET /api/dashboard/summary?active=true&assigned=true&completed=false}
     *
     * @param active whether to include the current user's active pull requests
     * @param assigned whether to include pull requests assigned to the current user for review
     * @param completed whether to include the current user's completed pull requests
     * @return the requested dashboard counts and refresh metadata
     */
    @GetMapping("/dashboard/summary")
    public Mono<DashboardSummaryDto> getDashboardSummary(
            @RequestParam(defaultValue = "true") boolean active,
            @RequestParam(defaultValue = "true") boolean assigned,
            @RequestParam(defaultValue = "false") boolean completed) {
        return pullRequestService.getSummary(
                new DashboardSummaryRequest(active, assigned, completed));
    }

    /**
     * Returns PR counts grouped by repository prefix rules from configuration.
     * Each group contains per-repository breakdowns (assigned + review counts).
     * Repositories matching no configured prefix appear in an "Other" catch-all.
     * {@code GET /api/dashboard/repository-groups}
     *
     * @return pull request counts grouped by repository
     */
    @GetMapping("/dashboard/repository-groups")
    public Mono<RepositoryGroupSummaryDto> getRepositoryGroups() {
        return pullRequestService.getRepositoryGroupSummary();
    }
}
