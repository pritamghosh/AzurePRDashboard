/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.service;

import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequestThread;
import io.github.pritamghosh.azuredashboard.model.AddPullRequestCommentRequest;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentStatus;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentsDto;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.Strings;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Business logic for pull request comments and comment threads.
 */
@Service
@RequiredArgsConstructor
public class PullRequestCommentService {

    private static final String ACTIVE = "active";
    private static final String CLOSED = "closed";
    private static final String UNKNOWN = "Unknown";
    private static final String REPOSITORY_ID_IS_MISSING_FOR_PULL_REQUEST =
            "Repository ID is missing for pull request ";

    private final AzureDevOpsClient client;

    /**
     * Returns comment threads and comment counts for a pull request.
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @return comment threads with their comments and status totals
     */
    public Mono<PullRequestCommentsDto> getCommentsByPullRequestId(int pullRequestId) {
        return client.getPullRequestById(pullRequestId)
                .flatMap(pr -> {
                    String repositoryId = pr.getRepository() != null ? pr.getRepository().getId() : null;
                    if (repositoryId == null) {
                        return Mono.error(new IllegalStateException(
                                REPOSITORY_ID_IS_MISSING_FOR_PULL_REQUEST + pullRequestId));
                    }
                    return client.getCommentThreadsByPullRequestId(repositoryId, pullRequestId)
                            .map(this::toPullRequestCommentsDto);
                });
    }

    /**
     * Adds a comment to a pull request or replies to an existing comment thread.
     *
     * @param request pull request ID, optional thread ID, and comment content
     * @return a publisher that completes when the comment is created
     */
    public Mono<Void> addCommentToPullRequest(AddPullRequestCommentRequest request) {
        int pullRequestId = request.pullRequestId();
        return client.getPullRequestById(pullRequestId)
                .flatMap(pr -> {
                    String repositoryId = pr.getRepository() != null ? pr.getRepository().getId() : null;
                    if (repositoryId == null) {
                        return Mono.error(new IllegalStateException(
                                REPOSITORY_ID_IS_MISSING_FOR_PULL_REQUEST + pullRequestId));
                    }
                    if (request.threadId() == null) {
                        return client.createCommentThreadOnPullRequest(repositoryId, pullRequestId, request.content());
                    }
                    int threadId = request.threadId();
                    return client.getCommentThreadsByPullRequestId(repositoryId, pullRequestId)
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
                                return client.addReplyToCommentThread(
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
     * @param threadId comment thread ID
     * @param status new thread status
     * @return a publisher that completes when the status is updated
     */
    public Mono<Void> updateCommentThreadStatusByPullRequestId(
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
                    return client.updateCommentThreadStatus(repositoryId, pullRequestId, threadId, status);
                });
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
}
