/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.service;

import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequest;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequestThread;
import io.github.pritamghosh.azuredashboard.context.CurrentUserContext;
import io.github.pritamghosh.azuredashboard.model.AddPullRequestCommentRequest;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentStatus;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentsDto;

import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.Strings;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Business logic for pull request comments and comment threads.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PullRequestCommentService {

    private static final String ACTIVE = "active";
    private static final String CLOSED = "closed";
    private static final String UNKNOWN = "Unknown";
    private static final String REPOSITORY_ID_IS_MISSING_FOR_PULL_REQUEST =
            "Repository ID is missing for pull request ";

    private final AzureDevOpsClient client;
    private final CurrentUserContext currentUserContext;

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
                        IllegalStateException error = new IllegalStateException(
                                REPOSITORY_ID_IS_MISSING_FOR_PULL_REQUEST + pullRequestId);
                        log.error(
                                "Unable to get comments for pullRequestId={}: {}",
                                pullRequestId, error.getMessage());
                        return Mono.error(error);
                    }
                    return Mono.zip(
                                    client.getCommentThreadsByPullRequestId(repositoryId, pullRequestId),
                                    currentUserContext.getUserId())
                            .map(result -> toPullRequestCommentsDto(result.getT1(), result.getT2()));
                });
    }

    /**
     * Adds a comment to a pull request or replies to an existing comment thread.
     *
     * @param request pull request ID, optional thread ID, and comment content
     * @return the updated comment thread
     */
    public Mono<PullRequestCommentsDto.CommentThread> addCommentToPullRequest(AddPullRequestCommentRequest request) {
        int pullRequestId = request.pullRequestId();
        String action = request.threadId() == null ? "add-comment" : "add-reply";
        return Mono.defer(() -> {
            log.info(
                    "Pull request comment action started: action={} pullRequestId={} threadId={} status=started",
                    action, pullRequestId, request.threadId());
            return client.getPullRequestById(pullRequestId)
                    .flatMap(pr -> {
                        String repositoryId = pr.getRepository() != null ? pr.getRepository().getId() : null;
                        if (repositoryId == null) {
                            IllegalStateException error = new IllegalStateException(
                                    REPOSITORY_ID_IS_MISSING_FOR_PULL_REQUEST + pullRequestId);
                            log.error(
                                    "Unable to add comment for pullRequestId={} threadId={}: {}",
                                    pullRequestId, request.threadId(), error.getMessage());
                            return Mono.error(error);
                        }
                        Mono<AzurePullRequestThread> updatedThread;
                        if (request.threadId() == null) {
                            updatedThread = client.createCommentThreadOnPullRequest(
                                            repositoryId, pullRequestId, request.content())
                                    .flatMap(createdThread -> client.getCommentThreadById(
                                            repositoryId, pullRequestId, createdThread.getId()));
                        } else {
                            int threadId = request.threadId();
                            updatedThread = client.getCommentThreadsByPullRequestId(repositoryId, pullRequestId)
                                    .flatMap(threads -> {
                                        AzurePullRequestThread targetThread = threads.stream()
                                                .filter(thread -> thread.getId() == threadId)
                                                .findFirst()
                                                .orElseThrow(() -> new IllegalArgumentException(
                                                        "Comment thread " + threadId
                                                                + " was not found on pull request " + pullRequestId));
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
                                                        request.content())
                                                .then(client.getCommentThreadById(
                                                        repositoryId, pullRequestId, threadId));
                                    });
                        }
                        return updatedThread.zipWith(currentUserContext.getUserId())
                                .map(result -> toCommentThreadDto(result.getT1(), result.getT2()));
                    });
        })
                .doOnSuccess(_ -> log.info(
                        "Pull request comment action completed: action={} pullRequestId={} threadId={} status=success",
                        action, pullRequestId, request.threadId()))
                .doOnError(error -> log.warn(
                        "Pull request comment action completed: action={} pullRequestId={} threadId={} "
                                + "status=failed errorType={}",
                        action, pullRequestId, request.threadId(), error.getClass().getSimpleName()));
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
        return Mono.defer(() -> {
            log.info(
                    "Pull request comment action started: action=update-thread-status pullRequestId={} "
                            + "threadId={} requestedStatus={} status=started",
                    pullRequestId, threadId, status);
            return client.getPullRequestById(pullRequestId)
                    .flatMap(pr -> {
                        String repositoryId = pr.getRepository() != null ? pr.getRepository().getId() : null;
                        if (repositoryId == null) {
                            IllegalStateException error = new IllegalStateException(
                                    REPOSITORY_ID_IS_MISSING_FOR_PULL_REQUEST + pullRequestId);
                            log.error(
                                    "Unable to update comment thread status for pullRequestId={} threadId={}: {}",
                                    pullRequestId, threadId, error.getMessage());
                            return Mono.error(error);
                        }
                        return client.updateCommentThreadStatus(repositoryId, pullRequestId, threadId, status);
                    });
        })
                .doOnSuccess(_ -> log.info(
                        "Pull request comment action completed: action=update-thread-status pullRequestId={} "
                                + "threadId={} requestedStatus={} status=success",
                        pullRequestId, threadId, status))
                .doOnError(error -> log.warn(
                        "Pull request comment action completed: action=update-thread-status pullRequestId={} "
                                + "threadId={} requestedStatus={} status=failed errorType={}",
                        pullRequestId, threadId, status, error.getClass().getSimpleName()));
    }

    /**
     * Deletes a comment or reply written by the authenticated user.
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param commentId comment ID to delete
     * @return the updated comment thread; it signals
     *         {@link IllegalArgumentException} when the thread or comment does not exist and
     *         {@link SecurityException} when the comment was written by another user
     */
    public Mono<PullRequestCommentsDto.CommentThread> deleteCommentByPullRequestId(
            int pullRequestId,
            int threadId,
            int commentId) {
        return Mono.defer(() -> {
            log.info(
                    "Pull request comment action started: action=delete-comment pullRequestId={} "
                            + "threadId={} commentId={} status=started",
                    pullRequestId, threadId, commentId);
            return client.getPullRequestById(pullRequestId)
                    .flatMap(pr -> {
                        String repositoryId = pr.getRepository() != null ? pr.getRepository().getId() : null;
                        if (repositoryId == null) {
                            IllegalStateException error = new IllegalStateException(
                                    REPOSITORY_ID_IS_MISSING_FOR_PULL_REQUEST + pullRequestId);
                            log.error(
                                    "Unable to delete comment for pullRequestId={} threadId={} commentId={}: {}",
                                    pullRequestId, threadId, commentId, error.getMessage());
                            return Mono.error(error);
                        }
                        return Mono.zip(
                                        client.getCommentThreadsByPullRequestId(repositoryId, pullRequestId),
                                        currentUserContext.getUserId())
                                .flatMap(result -> {
                                    AzurePullRequestThread.Comment comment =
                                            findActiveComment(result.getT1(), pullRequestId, threadId, commentId);
                                    String authorId =
                                            comment.getAuthor() == null ? null : comment.getAuthor().getId();
                                    if (!Strings.CI.equals(authorId, result.getT2())) {
                                        SecurityException error = new SecurityException(
                                                "Only the author can delete comment " + commentId);
                                        log.warn(
                                                "Cannot delete comment not owned by current user: "
                                                        + "pullRequestId={} threadId={} commentId={}",
                                                pullRequestId, threadId, commentId);
                                        return Mono.error(error);
                                    }
                                    return client.deleteCommentFromThread(
                                                    repositoryId, pullRequestId, threadId, commentId)
                                            .then(client.getCommentThreadById(repositoryId, pullRequestId, threadId))
                                            .map(updatedThread ->
                                                    toCommentThreadDto(updatedThread, result.getT2()));
                                });
                    });
        })
                .doOnSuccess(_ -> log.info(
                        "Pull request comment action completed: action=delete-comment pullRequestId={} "
                                + "threadId={} commentId={} status=success",
                        pullRequestId, threadId, commentId))
                .doOnError(error -> log.warn(
                        "Pull request comment action completed: action=delete-comment pullRequestId={} "
                                + "threadId={} commentId={} status=failed errorType={}",
                        pullRequestId, threadId, commentId, error.getClass().getSimpleName()));
    }

    /**
     * Updates a comment written by the authenticated user and returns its updated thread.
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param commentId comment ID
     * @param content updated comment text
     * @return the updated comment thread; it signals
     *         {@link IllegalArgumentException} when the thread or comment does not exist and
     *         {@link SecurityException} when the comment was written by another user
     */
    public Mono<PullRequestCommentsDto.CommentThread> updateCommentByPullRequestId(
            int pullRequestId,
            int threadId,
            int commentId,
            String content) {
        return Mono.defer(() -> {
            log.info(
                    "Pull request comment action started: action=update-comment pullRequestId={} "
                            + "threadId={} commentId={} status=started",
                    pullRequestId, threadId, commentId);
            return client.getPullRequestById(pullRequestId)
                    .flatMap(pr -> {
                        String repositoryId = pr.getRepository() != null ? pr.getRepository().getId() : null;
                        if (repositoryId == null) {
                            IllegalStateException error = new IllegalStateException(
                                    REPOSITORY_ID_IS_MISSING_FOR_PULL_REQUEST + pullRequestId);
                            log.error(
                                    "Unable to update comment for pullRequestId={} threadId={} commentId={}: {}",
                                    pullRequestId, threadId, commentId, error.getMessage());
                            return Mono.error(error);
                        }
                        return Mono.zip(
                                        client.getCommentThreadsByPullRequestId(repositoryId, pullRequestId),
                                        currentUserContext.getUserId())
                                .flatMap(result -> {
                                    AzurePullRequestThread.Comment comment =
                                            findActiveComment(result.getT1(), pullRequestId, threadId, commentId);
                                    String authorId =
                                            comment.getAuthor() == null ? null : comment.getAuthor().getId();
                                    if (!Strings.CI.equals(authorId, result.getT2())) {
                                        SecurityException error = new SecurityException(
                                                "Only the author can update comment " + commentId);
                                        log.warn(
                                                "Cannot update comment not owned by current user: "
                                                        + "pullRequestId={} threadId={} commentId={}",
                                                pullRequestId, threadId, commentId);
                                        return Mono.error(error);
                                    }
                                    return client.updateCommentInThread(
                                                    repositoryId, pullRequestId, threadId, commentId, content)
                                            .then(client.getCommentThreadById(repositoryId, pullRequestId, threadId))
                                            .map(updatedThread ->
                                                    toCommentThreadDto(updatedThread, result.getT2()));
                                });
                    });
        })
                .doOnSuccess(_ -> log.info(
                        "Pull request comment action completed: action=update-comment pullRequestId={} "
                                + "threadId={} commentId={} status=success",
                        pullRequestId, threadId, commentId))
                .doOnError(error -> log.warn(
                        "Pull request comment action completed: action=update-comment pullRequestId={} "
                                + "threadId={} commentId={} status=failed errorType={}",
                        pullRequestId, threadId, commentId, error.getClass().getSimpleName()));
    }

    /**
     * Adds the authenticated user's like to a comment.
     *
     * @param repositoryId Azure DevOps repository ID
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param commentId comment ID
     * @return the updated comment details
     */
    public Mono<PullRequestCommentsDto.Comment> likeCommentByPullRequestId(
            String repositoryId,
            int pullRequestId,
            int threadId,
            int commentId) {
        return Mono.defer(() -> {
            log.info(
                    "Pull request comment action started: action=like-comment pullRequestId={} "
                            + "repositoryId={} threadId={} commentId={} status=started",
                    pullRequestId, repositoryId, threadId, commentId);
            return updateCommentLikeByPullRequestId(repositoryId, pullRequestId, threadId, commentId, true);
        })
                .doOnSuccess(_ -> log.info(
                        "Pull request comment action completed: action=like-comment pullRequestId={} "
                                + "repositoryId={} threadId={} commentId={} status=success",
                        pullRequestId, repositoryId, threadId, commentId))
                .doOnError(error -> log.warn(
                        "Pull request comment action completed: action=like-comment pullRequestId={} "
                                + "repositoryId={} threadId={} commentId={} status=failed errorType={}",
                        pullRequestId, repositoryId, threadId, commentId, error.getClass().getSimpleName()));
    }

    /**
     * Removes the authenticated user's like from a comment.
     *
     * @param repositoryId Azure DevOps repository ID
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param commentId comment ID
     * @return the updated comment details
     */
    public Mono<PullRequestCommentsDto.Comment> unlikeCommentByPullRequestId(
            String repositoryId,
            int pullRequestId,
            int threadId,
            int commentId) {
        return Mono.defer(() -> {
            log.info(
                    "Pull request comment action started: action=unlike-comment pullRequestId={} "
                            + "repositoryId={} threadId={} commentId={} status=started",
                    pullRequestId, repositoryId, threadId, commentId);
            return updateCommentLikeByPullRequestId(repositoryId, pullRequestId, threadId, commentId, false);
        })
                .doOnSuccess(_ -> log.info(
                        "Pull request comment action completed: action=unlike-comment pullRequestId={} "
                                + "repositoryId={} threadId={} commentId={} status=success",
                        pullRequestId, repositoryId, threadId, commentId))
                .doOnError(error -> log.warn(
                        "Pull request comment action completed: action=unlike-comment pullRequestId={} "
                                + "repositoryId={} threadId={} commentId={} status=failed errorType={}",
                        pullRequestId, repositoryId, threadId, commentId, error.getClass().getSimpleName()));
    }

    private Mono<PullRequestCommentsDto.Comment> updateCommentLikeByPullRequestId(
            String repositoryId,
            int pullRequestId,
            int threadId,
            int commentId,
            boolean liked) {
        Mono<Void> reactionRequest = liked
                ? client.addLikeToComment(repositoryId, pullRequestId, threadId, commentId)
                : client.removeLikeFromComment(repositoryId, pullRequestId, threadId, commentId);
        return reactionRequest
                .then(client.getCommentById(repositoryId, pullRequestId, threadId, commentId))
                .zipWith(currentUserContext.getUserId())
                .map(result -> toCommentDto(result.getT1(), List.of(), result.getT2()));
    }

    private AzurePullRequestThread.Comment findActiveComment(
            List<AzurePullRequestThread> threads,
            int pullRequestId,
            int threadId,
            int commentId) {
        AzurePullRequestThread thread = threads.stream()
                .filter(candidate -> candidate.getId() == threadId)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Comment thread " + threadId + " was not found on pull request " + pullRequestId));
        return CollectionUtils.emptyIfNull(thread.getComments()).stream()
                .filter(comment -> comment.getId() == commentId && !comment.isDeleted())
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Comment " + commentId + " was not found in thread " + threadId));
    }

    private PullRequestCommentsDto toPullRequestCommentsDto(List<AzurePullRequestThread> threads, String currentUserId) {
        List<AzurePullRequestThread> explicitCommentThreads = threads.stream()
                .filter(thread -> !CollectionUtils.emptyIfNull(thread.getComments()).stream()
                        .allMatch(AzurePullRequestThread.Comment::isDeleted))
                .filter(thread -> !explicitComments(thread).isEmpty())
                .sorted(Comparator.comparing(
                        this::latestParentCommentDate,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        int totalComments = explicitCommentThreads.size();
        return new PullRequestCommentsDto(
                totalComments,
                countThreads(explicitCommentThreads, ACTIVE),
                countThreads(explicitCommentThreads, "resolved", "fixed", CLOSED),
                explicitCommentThreads.stream()
                        .map(thread -> toCommentThreadDto(thread, currentUserId))
                        .toList());
    }

    private Instant latestParentCommentDate(AzurePullRequestThread thread) {
        return explicitComments(thread).stream()
                .filter(comment -> comment.getParentCommentId() == null || comment.getParentCommentId() == 0)
                .map(AzurePullRequestThread.Comment::getPublishedDate)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);
    }

    private List<AzurePullRequestThread.Comment> explicitComments(AzurePullRequestThread thread) {
        return CollectionUtils.isEmpty(thread.getComments())
                ? List.of()
                : thread.getComments().stream()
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

    private PullRequestCommentsDto.CommentThread toCommentThreadDto(
            AzurePullRequestThread thread,
            String currentUserId) {
        List<AzurePullRequestThread.Comment> comments = explicitComments(thread);
        Set<Integer> commentIds = comments.stream()
                .map(AzurePullRequestThread.Comment::getId)
                .collect(Collectors.toSet());
        List<PullRequestCommentsDto.Comment> rootComments = comments.stream()
                .filter(comment -> comment.getParentCommentId() == null
                        || comment.getParentCommentId() == 0
                        || !commentIds.contains(comment.getParentCommentId()))
                .sorted(commentDateDescending())
                .map(comment -> toCommentDto(comment, comments, currentUserId))
                .toList();
        return new PullRequestCommentsDto.CommentThread(thread.getId(), thread.getStatus(), rootComments);
    }

    private PullRequestCommentsDto.Comment toCommentDto(
            AzurePullRequestThread.Comment comment,
            List<AzurePullRequestThread.Comment> allComments,
            String currentUserId) {
        String author = Objects.toString(
                comment.getAuthor() == null ? null : comment.getAuthor().getDisplayName(), UNKNOWN);
        List<PullRequestCommentsDto.Comment> replies = allComments.stream()
                .filter(reply -> Objects.equals(reply.getParentCommentId(), comment.getId()))
                .sorted(commentDateDescending())
                .map(reply -> toCommentDto(reply, allComments, currentUserId))
                .toList();
        List<AzurePullRequest.Identity> usersLiked =
                CollectionUtils.emptyIfNull(comment.getUsersLiked()).stream()
                        .filter(Objects::nonNull)
                        .toList();
        return new PullRequestCommentsDto.Comment(
                comment.getId(),
                comment.getContent(),
                author,
                comment.getAuthor() == null ? null : comment.getAuthor().getId(),
                comment.getAuthor() == null ? null : comment.getAuthor().getImageUrl(),
                comment.getPublishedDate(),
                comment.getParentCommentId(),
                comment.isDeleted(),
                usersLiked.stream()
                        .anyMatch(identity -> Strings.CI.equals(identity.getId(), currentUserId)),
                (int) usersLiked.stream()
                        .map(AzurePullRequest.Identity::getId)
                        .filter(Objects::nonNull)
                        .distinct()
                        .count(),
                replies);
    }

    private Comparator<AzurePullRequestThread.Comment> commentDateDescending() {
        return Comparator.comparing(
                AzurePullRequestThread.Comment::getPublishedDate,
                Comparator.nullsLast(Comparator.reverseOrder()));
    }
}
