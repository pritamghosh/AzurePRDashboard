/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.service;

import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient;
import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient.PolicyEvaluation;
import io.github.pritamghosh.azuredashboard.client.PullRequestSearchCriteria;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequest;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequestThread;
import io.github.pritamghosh.azuredashboard.config.AzureDevOpsProperties;
import io.github.pritamghosh.azuredashboard.config.RepositoryGroupConfig;
import io.github.pritamghosh.azuredashboard.context.CurrentUserContext;
import io.github.pritamghosh.azuredashboard.model.AddPullRequestCommentRequest;
import io.github.pritamghosh.azuredashboard.model.DashboardSummaryDto;
import io.github.pritamghosh.azuredashboard.model.DashboardSummaryRequest;
import io.github.pritamghosh.azuredashboard.model.PolicyEvaluationDto;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentStatus;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentsDto;
import io.github.pritamghosh.azuredashboard.model.PullRequestDto;
import io.github.pritamghosh.azuredashboard.model.PullRequestPage;
import io.github.pritamghosh.azuredashboard.model.PullRequestQuery;
import io.github.pritamghosh.azuredashboard.model.RepositoryCountDto;
import io.github.pritamghosh.azuredashboard.model.RepositoryGroupDto;
import io.github.pritamghosh.azuredashboard.model.RepositoryGroupSummaryDto;
import io.github.pritamghosh.azuredashboard.model.ReviewerDto;
import io.github.pritamghosh.azuredashboard.model.WorkItemDto;

import java.time.Instant;
import java.time.Period;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Business logic layer.
 *
 *<p>Resolves the current user's identity once, then queries Azure DevOps for:
 * 1. Pull requests created by the user   → "My Pull Requests"
 * 2. Pull requests where user is reviewer → "Awaiting My Review"
 * 3. Repository group summary             → counts grouped by configured prefix rules
 */
@Service
@RequiredArgsConstructor
public class PullRequestService {
    /** Azure DevOps status used for completed pull requests. */
    public static final String CLOSED = "closed";
    /** Display value used when a pull request field is unavailable. */
    public static final String UNKNOWN = "Unknown";
    /** Azure DevOps status used for active pull requests. */
    public static final String ACTIVE = "active";
    /** Error message prefix used when a pull request has no repository ID. */
    public static final String REPOSITORY_ID_IS_MISSING_FOR_PULL_REQUEST = "Repository ID is missing for pull request ";
    private static final String PR_LINK_FORMAT = "https://%s.visualstudio.com/%s/_git/%s/pullrequest/%s";
    private final AzureDevOpsClient client;
    private final AzureDevOpsProperties props;
    private final CurrentUserContext userContext;

    // ── Public API ─────────────────────────────────────────────────────────

    /**
     * Returns active pull requests created by the authenticated user.
     *
     * @return the current user's active pull requests
     */
    public Mono<List<PullRequestDto>> getMyPullRequests() {
        return userContext.getUserId().flatMap(userId -> {
            PullRequestSearchCriteria criteria = PullRequestSearchCriteria.builder()
                    .creatorId(userId)
                    .status(ACTIVE)
                    .build();
            return client.getPullRequests(criteria)
                    .map(prs -> prs.stream().map(pr -> toDto(pr, userId)).toList());
        });
    }

    /**
     * Returns pull requests created by the authenticated user and completed since the cutoff.
     *
     * @param query completion cutoff and pagination settings
     * @return the requested page of completed pull requests
     */
    public Mono<PullRequestPage> getMyCompletedPullRequests(PullRequestQuery query) {
        return userContext.getUserId().flatMap(userId ->
                                                       getCompletedPullRequestPage(userId, query).map(batch -> {
                                                           List<PullRequestDto> matchingPullRequests = batch.items().stream()
                                                                   .filter(pr -> pr.getClosedDate() != null
                                                                           && !Instant.parse(pr.getClosedDate()).isBefore(query.completedSince()))
                                                                   .sorted(Comparator.comparing((AzurePullRequest pr) -> Instant.parse(pr.getClosedDate()))
                                                                                   .reversed())
                                                                   .map(pr -> toDto(pr, userId))
                                                                   .toList();
                                                           return new PullRequestPage(
                                                                   matchingPullRequests,
                                                                   query.page(),
                                                                   query.pageSize(),
                                                                   batch.hasNext());
                                                       }));
    }

    /**
     * Returns active pull requests where the authenticated user is a reviewer.
     *
     * @return active pull requests assigned to the current user for review
     */
    public Mono<List<PullRequestDto>> getReviewPullRequests() {
        return userContext.getUserId().flatMap(userId -> {
            PullRequestSearchCriteria criteria = PullRequestSearchCriteria.builder()
                    .reviewerId(userId)
                    .status(ACTIVE)
                    .build();
            return client.getPullRequests(criteria)
                    .map(prs -> prs.stream().map(pr -> toDto(pr, userId)).toList());
        });
    }

    /**
     * Builds dashboard counts for the requested categories and records their refresh time.
     *
     * @param request selects which pull request categories to count
     * @return the requested counts and the completed-period cutoff
     */
    public Mono<DashboardSummaryDto> getSummary(DashboardSummaryRequest request) {
        return userContext.getUserId().flatMap(userId -> {
            Period completedTimeframe = props.getPr().getMy().getCompleted().defaultTimeframe();
            Instant now = Instant.now();
            Instant completedSince = now.atZone(ZoneId.systemDefault()).minus(completedTimeframe).toInstant();
            Mono<List<AzurePullRequest>> activeMono = request.active()
                    ? client.getPullRequests(
                    PullRequestSearchCriteria.builder().creatorId(userId).status(ACTIVE).build())
                    : Mono.just(List.of());
            Mono<List<AzurePullRequest>> assignedMono = request.assigned()
                    ? client.getPullRequests(
                    PullRequestSearchCriteria.builder().reviewerId(userId).status(ACTIVE).build())
                    : Mono.just(List.of());
            Mono<List<AzurePullRequest>> completedMono = request.completed()
                    ? client.getPullRequests(
                    PullRequestSearchCriteria.builder()
                            .creatorId(userId)
                            .status("completed")
                            .queryTimeRangeType(CLOSED)
                            .minTime(completedSince)
                            .build())
                    : Mono.just(List.of());

            return Mono.zip(activeMono, assignedMono, completedMono)
                    .map(t -> new DashboardSummaryDto(
                            t.getT1().size(),
                            t.getT3().size(),
                            completedSince,
                            t.getT2().size(),
                            now));
        });
    }

    /**
     * Refreshes a single pull request by ID and returns an updated DTO.
     * Used by the per-row refresh button on the dashboard.
     * The userId is used to resolve the vote and reviewer type.
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @return the refreshed pull request
     */
    public Mono<PullRequestDto> refreshPullRequest(int pullRequestId) {
        return userContext.getUserId()
                .flatMap(userId -> client.getPullRequestById(pullRequestId)
                        .map(pr -> toDto(pr, userId)));
    }

    /**
     * Returns comment threads and comment counts for a pull request.
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @return comment threads with their comments and status totals
     */
    public Mono<PullRequestCommentsDto> getPullRequestComments(int pullRequestId) {
        return client.getPullRequestById(pullRequestId)
                .flatMap(pr -> {
                    String repositoryId = pr.getRepository() != null ? pr.getRepository().getId() : null;
                    if (repositoryId == null) {
                        return Mono.error(new IllegalStateException(
                                REPOSITORY_ID_IS_MISSING_FOR_PULL_REQUEST + pullRequestId));
                    }
                    return client.getPullRequestThreads(repositoryId, pullRequestId)
                            .map(this::toPullRequestCommentsDto);
                });
    }

    /**
     * Adds a comment to a pull request or replies to an existing comment thread.
     *
     * @param request pull request ID, optional thread ID, and comment content
     * @return a publisher that completes when the comment is created
     */
    public Mono<Void> addPullRequestComment(AddPullRequestCommentRequest request) {
        int pullRequestId = request.pullRequestId();
        return client.getPullRequestById(pullRequestId)
                .flatMap(pr -> {
                    String repositoryId = pr.getRepository() != null ? pr.getRepository().getId() : null;
                    if (repositoryId == null) {
                        return Mono.error(new IllegalStateException(
                                REPOSITORY_ID_IS_MISSING_FOR_PULL_REQUEST + pullRequestId));
                    }
                    if (request.threadId() == null) {
                        return client.createPullRequestComment(repositoryId, pullRequestId, request.content());
                    }
                    int threadId = request.threadId();
                    return client.getPullRequestThreads(repositoryId, pullRequestId)
                            .flatMap(threads -> {
                                AzurePullRequestThread targetThread = threads.stream()
                                        .filter(thread -> thread.getId() == threadId)
                                        .findFirst()
                                        .orElseThrow(() -> new IllegalArgumentException(
                                                "Comment thread " + threadId + " was not found on pull request "
                                                        + pullRequestId));
                                if (CollectionUtils.isEmpty(targetThread.getComments())) {
                                    throw new IllegalArgumentException(
                                            "Comment thread " + threadId + " has no parent comment");
                                }
                                int parentCommentId = targetThread.getComments().stream()
                                        .filter(comment -> comment.getParentCommentId() == null
                                                || comment.getParentCommentId() == 0)
                                        .mapToInt(AzurePullRequestThread.Comment::getId)
                                        .findFirst()
                                        .orElseThrow(() -> new IllegalArgumentException(
                                                "Comment thread " + threadId + " has no parent comment"));
                                return client.addPullRequestComment(
                                        repositoryId,
                                        pullRequestId,
                                        threadId,
                                        parentCommentId,
                                        request.content());
                            });
                });
    }

    /**
     * Changes the status of a comment thread on a pull request.
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId      comment thread ID
     * @param status        new thread status
     * @return a publisher that completes when the status is updated
     */
    public Mono<Void> updatePullRequestThreadStatus(
            int pullRequestId,
            int threadId,
            PullRequestCommentStatus status) {
        return client.getPullRequestById(pullRequestId)
                .flatMap(pr -> {
                    String repositoryId = pr.getRepository() != null ? pr.getRepository().getId() : null;
                    if (repositoryId == null) {
                        return Mono.error(new IllegalStateException(
                                REPOSITORY_ID_IS_MISSING_FOR_PULL_REQUEST + pullRequestId));
                    }
                    return client.updatePullRequestThreadStatus(repositoryId, pullRequestId, threadId, status);
                });
    }

    /**
     * Returns work items linked to the given pull request with title, type and state.
     * The PR is fetched first to obtain the repository ID required by the API.
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @return linked work items
     */
    public Mono<List<WorkItemDto>> getWorkItems(int pullRequestId) {
        return client.getPullRequestById(pullRequestId)
                .flatMap(pr -> {
                    String repoId = pr.getRepository() != null ? pr.getRepository().getId() : null;
                    if (repoId == null) {
                        return Mono.just(List.<WorkItemDto>of());
                    }
                    return client.getWorkItems(repoId, pullRequestId);
                })
                .onErrorReturn(List.of());
    }

    /**
     * Returns branch policy evaluation results for the given pull request.
     * Policies with status other than "approved" or "notApplicable" are especially
     * relevant — they explain why a PR cannot be merged.
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @return applicable branch policy evaluations
     */
    public Mono<List<PolicyEvaluationDto>> getPolicyEvaluations(int pullRequestId) {
        return userContext.getProjectId().flatMap(projectId ->
                                                          client.getPolicyEvaluations(projectId, pullRequestId)
                                                                  .map(evals -> evals.stream()
                                                                          .filter(e -> !Strings.CI.equals("notApplicable", e.getStatus()))
                                                                          .map(this::toPolicyEvaluationDto)
                                                                          .toList()));
    }

    private PolicyEvaluationDto toPolicyEvaluationDto(PolicyEvaluation e) {
        // policyType is at the evaluation root; fall back to configuration.type when absent
        String name = "Unknown policy";
        if (e.getPolicyType() != null && e.getPolicyType().getDisplayName() != null) {
            name = e.getPolicyType().getDisplayName();
        } else if (e.getConfiguration() != null && e.getConfiguration().getType() != null
                && e.getConfiguration().getType().getDisplayName() != null) {
            name = e.getConfiguration().getType().getDisplayName();
        }
        return new PolicyEvaluationDto(name, e.getStatus(), e.isBlocking());
    }

    /**
     * Returns PR counts grouped by the repository prefix rules defined in
     * azure.devops.repository-groups configuration.
     *
     *<p>Algorithm:
     * 1. Fetch assigned and review PR lists in parallel.
     * 2. Build a per-repository count map (assigned + review).
     * 3. For each repository, find the first group whose prefix matches
     * the repository name (case-insensitive startsWith).
     * 4. Aggregate totals per group.
     * 5. Repos matching no prefix go into the "Other" catch-all.
     * 6. Empty groups (no active PRs) are omitted from the response.
     *
     * @return active pull request counts grouped by repository
     */
    public Mono<RepositoryGroupSummaryDto> getRepositoryGroupSummary() {
        return userContext.getUserId().flatMap(userId ->
                                                       Mono.zip(
                                                                       client.getPullRequests(PullRequestSearchCriteria.builder()
                                                                                                      .creatorId(userId).status(ACTIVE).build()),
                                                                       client.getPullRequests(PullRequestSearchCriteria.builder()
                                                                                                      .reviewerId(userId).status(ACTIVE).build()))
                                                               .map(t -> toRepositoryGroupSummary(t.getT1(), t.getT2())));
    }

    private RepositoryGroupSummaryDto toRepositoryGroupSummary(
            List<AzurePullRequest> mine, List<AzurePullRequest> review) {
        // Build per-repository count map: repoName → [myCount, reviewCount]
        Map<String, int[]> repoCounts = new LinkedHashMap<>();
        for (AzurePullRequest pr : mine) {
            repoCounts.computeIfAbsent(repoName(pr), _ -> new int[2])[0]++;
        }
        for (AzurePullRequest pr : review) {
            repoCounts.computeIfAbsent(repoName(pr), _ -> new int[2])[1]++;
        }

        List<RepositoryGroupConfig> groupConfigs = props.getRepositoryGroups();

        // Accumulator per configured group (preserving config order)
        Map<String, GroupAccumulator> groupMap = new LinkedHashMap<>();
        for (RepositoryGroupConfig gc : groupConfigs) {
            groupMap.put(gc.getName(), new GroupAccumulator(gc.getName()));
        }
        GroupAccumulator ungroupedAccumulator = new GroupAccumulator("Other");

        // Route each repo to the correct group
        repoCounts.forEach((repo, c) -> {
            RepositoryCountDto repoCntDto = RepositoryCountDto.of(repo, c[0], c[1]);
            String matchedGroup = findGroup(repo, groupConfigs);
            if (matchedGroup != null) {
                groupMap.get(matchedGroup).add(repoCntDto);
            } else {
                ungroupedAccumulator.add(repoCntDto);
            }
        });

        // Build response — skip empty groups
        List<RepositoryGroupDto> groups = groupMap.values().stream()
                .filter(g -> CollectionUtils.isNotEmpty(g.repositories))
                .map(GroupAccumulator::toDto)
                .toList();

        RepositoryGroupDto ungrouped = CollectionUtils.isEmpty(ungroupedAccumulator.repositories)
                ? null
                : ungroupedAccumulator.toDto();

        return RepositoryGroupSummaryDto.of(groups, ungrouped);
    }

    // ── Private helpers ────────────────────────────────────────────────────

    private String repoName(AzurePullRequest pr) {
        return pr.getRepository() != null && pr.getRepository().getName() != null
                ? pr.getRepository().getName()
                : UNKNOWN;
    }

    private Mono<GroupAccumulator.CompletedPullRequestBatch> getCompletedPullRequestPage(
            String userId, PullRequestQuery query) {
        int pageSize = query.pageSize();
        int skip = Math.toIntExact((long) (query.page() - 1) * pageSize);
        return fetchCompletedPullRequests(userId, skip, pageSize, query.completedSince())
                .flatMap(pullRequests -> {
                    if (pullRequests.size() < pageSize) {
                        return Mono.just(new GroupAccumulator.CompletedPullRequestBatch(pullRequests, false));
                    }
                    int nextSkip = Math.addExact(skip, pageSize);
                    return fetchCompletedPullRequests(userId, nextSkip, 1, query.completedSince())
                            .map(nextPage -> new GroupAccumulator.CompletedPullRequestBatch(
                                    pullRequests, CollectionUtils.isNotEmpty(nextPage)));
                });
    }

    private Mono<List<AzurePullRequest>> fetchCompletedPullRequests(
            String userId, int skip, int top, Instant completedSince) {
        return client.getPullRequests(PullRequestSearchCriteria.builder()
                                              .creatorId(userId)
                                              .status("completed")
                                              .queryTimeRangeType(CLOSED)
                                              .minTime(completedSince)
                                              .top(top)
                                              .skip(skip)
                                              .build());
    }

    /**
     * Returns the name of the first group whose prefixes contain a match for
     * the given repository name (case-insensitive startsWith).
     * Returns null if no group matches.
     */
    private String findGroup(String repoName, List<RepositoryGroupConfig> configs) {
        for (RepositoryGroupConfig config : configs) {
            for (String prefix : config.getPrefixes()) {
                if (Strings.CI.startsWith(repoName, prefix)) {
                    return config.getName();
                }
            }
        }
        return null;
    }

    /**
     * Maps an AzurePullRequest to a PullRequestDto.
     *
     * @param pr     the raw Azure DevOps PR object
     * @param userId the current user's GUID; when non-null, the reviewers list is
     *               scanned to determine whether the user is Required or Optional.
     *               Pass null for PRs created by the user (assigned tab).
     */
    private PullRequestDto toDto(AzurePullRequest pr, String userId) {
        String repo = repoName(pr);
        String author = Objects.toString(
                pr.getCreatedBy() == null ? null : pr.getCreatedBy().getDisplayName(), UNKNOWN);
        String url = buildPrLink(pr);
        String reviewerType = resolveReviewerType(pr, userId);
        String group = resolveGroup(repo);
        PullRequestDto.MergeInfo mergeInfo = buildMergeInfo(pr, userId);

        return PullRequestDto.builder()
                .id(pr.getPullRequestId())
                .title(pr.getTitle())
                .repositoryName(repo)
                .targetBranch(normalizeTargetBranch(pr.getTargetRefName()))
                .status(pr.getStatus())
                .createdDate(pr.getCreationDate())
                .completedDate(pr.getClosedDate())
                .author(author)
                .url(url)
                .reviewerType(reviewerType)
                .group(group)
                .mergeInfo(mergeInfo)
                .build();
    }

    private String normalizeTargetBranch(String targetRefName) {
        String headsPrefix = "refs/heads/";
        return targetRefName != null && targetRefName.startsWith(headsPrefix)
                ? targetRefName.substring(headsPrefix.length())
                : targetRefName;
    }

    private PullRequestCommentsDto toPullRequestCommentsDto(List<AzurePullRequestThread> threads) {
        List<AzurePullRequestThread> explicitCommentThreads = threads.stream()
                .filter(thread -> !explicitComments(thread).isEmpty())
                .toList();
        int totalComments = explicitCommentThreads.size();
        return new PullRequestCommentsDto(
                totalComments,
                countThreads(explicitCommentThreads, ACTIVE),
                countThreads(explicitCommentThreads, "resolved", "fixed", CLOSED),
                explicitCommentThreads.stream().map(this::toCommentThreadDto).toList());
    }

    private List<AzurePullRequestThread.Comment> explicitComments(AzurePullRequestThread thread) {
        return CollectionUtils.isEmpty(thread.getComments())
                ? List.of()
                : thread.getComments().stream()
                .filter(Predicate.not(AzurePullRequestThread.Comment::isDeleted))
                .filter(this::isExplicitComment)
                .toList();
    }

    private boolean isExplicitComment(AzurePullRequestThread.Comment comment) {
        return Strings.CI.equals("text", comment.getCommentType());
    }

    private int countThreads(List<AzurePullRequestThread> threads, String... statuses) {
        return (int) threads.stream()
                .filter(thread -> Arrays.stream(statuses)
                        .anyMatch(status -> Strings.CI.equals(status, thread.getStatus())))
                .count();
    }

    private PullRequestCommentsDto.CommentThread toCommentThreadDto(AzurePullRequestThread thread) {
        List<AzurePullRequestThread.Comment> comments = explicitComments(thread);
        Set<Integer> commentIds = comments.stream()
                .map(AzurePullRequestThread.Comment::getId)
                .collect(Collectors.toSet());
        List<PullRequestCommentsDto.Comment> rootComments = comments.stream()
                .filter(comment -> comment.getParentCommentId() == null
                        || comment.getParentCommentId() == 0
                        || !commentIds.contains(comment.getParentCommentId()))
                .map(comment -> toCommentDto(comment, comments))
                .toList();
        return new PullRequestCommentsDto.CommentThread(thread.getId(), thread.getStatus(), rootComments);
    }

    private PullRequestCommentsDto.Comment toCommentDto(
            AzurePullRequestThread.Comment comment,
            List<AzurePullRequestThread.Comment> allComments) {
        String author = Objects.toString(
                comment.getAuthor() == null ? null : comment.getAuthor().getDisplayName(), UNKNOWN);
        List<PullRequestCommentsDto.Comment> replies = allComments.stream()
                .filter(reply -> Objects.equals(reply.getParentCommentId(), comment.getId()))
                .map(reply -> toCommentDto(reply, allComments))
                .toList();
        return new PullRequestCommentsDto.Comment(
                comment.getId(),
                comment.getContent(),
                author,
                comment.getAuthor() == null ? null : comment.getAuthor().getImageUrl(),
                comment.getParentCommentId(),
                comment.isDeleted(),
                replies);
    }

    private PullRequestDto.MergeInfo buildMergeInfo(AzurePullRequest pr, String userId) {
        String mergeStatus = Objects.toString(pr.getMergeStatus(), "notSet");
        boolean draft = pr.isDraft();
        // Ready only when merge checks passed, not a draft, and no required reviewer is still pending
        boolean readyToMerge = Strings.CI.equals("succeeded", mergeStatus)
                && !draft
                && !pr.hasUnresolvedRequiredReviewers();

        // Current user's vote (only meaningful for review PRs)
        String myVote = null;
        if (StringUtils.isNotBlank(userId) && CollectionUtils.isNotEmpty(pr.getReviewers())) {
            myVote = pr.getReviewers().stream()
                    .filter(r -> Strings.CI.equals(userId, r.getId()))
                    .findFirst()
                    .map(r -> mapVote(r.getVote()))
                    .orElse(null);
        }

        // Auto-complete
        String autoCompleteSetBy = null;
        String autoCompleteMergeStrategy = null;
        boolean autoCompleteDeleteBranch = false;
        boolean autoCompleteTransitionWorkItems = false;
        if (pr.getAutoCompleteSetBy() != null) {
            autoCompleteSetBy = pr.getAutoCompleteSetBy().getDisplayName();
            if (pr.getCompletionOptions() != null) {
                autoCompleteMergeStrategy = pr.getCompletionOptions().getMergeStrategy();
                autoCompleteDeleteBranch = pr.getCompletionOptions().isDeleteSourceBranch();
                autoCompleteTransitionWorkItems = pr.getCompletionOptions().isTransitionWorkItems();
            }
        }

        return new PullRequestDto.MergeInfo(
                mergeStatus, readyToMerge, draft, myVote,
                autoCompleteSetBy, autoCompleteMergeStrategy,
                autoCompleteDeleteBranch, autoCompleteTransitionWorkItems,
                buildReviewerDtos(pr));
    }

    /**
     * Maps the PR's raw reviewer list to DTOs, sorted required-first then by display name.
     */
    private List<ReviewerDto> buildReviewerDtos(AzurePullRequest pr) {
        if (CollectionUtils.isEmpty(pr.getReviewers())) {
            return List.of();
        }
        return pr.getReviewers().stream()
                .sorted((a, b) -> {
                    if (a.isRequired() != b.isRequired()) {
                        return a.isRequired() ? -1 : 1;
                    }
                    return Strings.CI.compare(
                            Objects.toString(a.getDisplayName(), UNKNOWN),
                            Objects.toString(b.getDisplayName(), UNKNOWN));
                })
                .map(r -> new ReviewerDto(
                        Objects.toString(r.getDisplayName(), UNKNOWN),
                        mapVote(r.getVote()),
                        r.isRequired(),
                        r.isHasDeclined()))
                .toList();
    }

    /**
     * Maps Azure DevOps integer vote to a human-readable string.
     */
    private String mapVote(int vote) {
        return switch (vote) {
            case 10 -> "Approved";
            case 5 -> "ApprovedWithSuggestions";
            case -5 -> "WaitingForAuthor";
            case -10 -> "Rejected";
            default -> "NoVote";
        };
    }

    /**
     * Resolves the configured group name for a repository.
     * Falls back to "Other" if no prefix matches or no groups are configured.
     */
    private String resolveGroup(String repo) {
        String matched = findGroup(repo, props.getRepositoryGroups());
        return matched != null ? matched : "Other";
    }

    /**
     * Finds the current user in the PR's reviewers list and returns
     * "Required" or "Optional". Returns null when userId is null or
     * the user is not found in the list.
     */
    private String resolveReviewerType(AzurePullRequest pr, String userId) {
        if (StringUtils.isBlank(userId) || CollectionUtils.isEmpty(pr.getReviewers())) {
            return null;
        }
        return pr.getReviewers().stream()
                .filter(r -> Strings.CI.equals(userId, r.getId()))
                .findFirst()
                .map(r -> r.isRequired() ? "Required" : "Optional")
                .orElse(null);
    }

    private String buildPrLink(AzurePullRequest pr) {

        return String.format(PR_LINK_FORMAT,
                             props.getOrganization().toLowerCase(),
                             pr.getRepository().getProject().name(),
                             pr.getRepository().getName(),
                             pr.getPullRequestId());
    }

    // ── Inner accumulator (used only during grouping) ──────────────────────

    private static class GroupAccumulator {
        final String name;
        final List<RepositoryCountDto> repositories = new ArrayList<>();
        int myTotal = 0;
        int reviewTotal = 0;

        GroupAccumulator(String name) {
            this.name = name;
        }

        void add(RepositoryCountDto repo) {
            repositories.add(repo);
            myTotal += repo.getMyCount();
            reviewTotal += repo.getReviewCount();
        }

        RepositoryGroupDto toDto() {
            List<RepositoryCountDto> sorted = repositories.stream()
                    .sorted((a, b) -> a.getRepositoryName().compareToIgnoreCase(b.getRepositoryName()))
                    .toList();
            return RepositoryGroupDto.of(name, myTotal, reviewTotal, sorted);
        }

        private record CompletedPullRequestBatch(List<AzurePullRequest> items, boolean hasNext) {
        }
    }
}
