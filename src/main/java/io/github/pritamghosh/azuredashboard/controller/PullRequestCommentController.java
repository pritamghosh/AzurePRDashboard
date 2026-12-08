/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.controller;

import io.github.pritamghosh.azuredashboard.model.AddPullRequestCommentRequest;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentsDto;
import io.github.pritamghosh.azuredashboard.model.UpdatePullRequestCommentRequest;
import io.github.pritamghosh.azuredashboard.model.UpdatePullRequestCommentStatusRequest;
import io.github.pritamghosh.azuredashboard.service.PullRequestCommentService;

import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

/**
 * REST controller for pull request comment threads and replies.
 */
@RestController
@RequestMapping("/api")
@CrossOrigin(origins = {"http://localhost:5173", "http://localhost:3000"})
@RequiredArgsConstructor
public class PullRequestCommentController {

    private final PullRequestCommentService pullRequestCommentService;

    /**
     * Returns comment threads, comment details, and thread status counts for a pull request.
     * {@code GET /api/pullrequests/{pullRequestId}/comments}
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @return comment threads and status counts
     */
    @GetMapping("/pullrequests/{pullRequestId}/comments")
    public Mono<PullRequestCommentsDto> getCommentsByPullRequestId(
            @PathVariable("pullRequestId") int pullRequestId) {
        return pullRequestCommentService.getCommentsByPullRequestId(pullRequestId);
    }

    /**
     * Adds a reply to an existing comment thread, or creates a new thread when threadId is omitted.
     * {@code POST /api/pullrequests/comments}
     *
     * @param request pull request ID, optional thread ID, and comment content
     * @return the updated comment thread
     */
    @PostMapping("/pullrequests/comments")
    public Mono<PullRequestCommentsDto.CommentThread> addCommentToPullRequest(
            @RequestBody AddPullRequestCommentRequest request) {
        if (request.pullRequestId() < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "pullRequestId must be positive");
        }
        if (request.threadId() != null && request.threadId() < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "threadId must be positive");
        }
        if (StringUtils.isBlank(request.content())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "content must not be blank");
        }
        return pullRequestCommentService.addCommentToPullRequest(request)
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
    public Mono<Void> updateCommentThreadStatusByPullRequestId(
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
        return pullRequestCommentService.updateCommentThreadStatusByPullRequestId(
                pullRequestId, threadId, request.status());
    }

    /**
     * Deletes a comment or reply written by the authenticated user.
     * {@code DELETE /api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}}
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param commentId comment ID to delete
     * @return the updated comment thread
     */
    @DeleteMapping("/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}")
    public Mono<PullRequestCommentsDto.CommentThread> deleteCommentByPullRequestId(
            @PathVariable int pullRequestId,
            @PathVariable int threadId,
            @PathVariable int commentId) {
        if (pullRequestId < 1 || threadId < 1 || commentId < 1) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "pullRequestId, threadId and commentId must be positive");
        }
        return pullRequestCommentService.deleteCommentByPullRequestId(pullRequestId, threadId, commentId)
                .onErrorMap(IllegalArgumentException.class,
                            e -> new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e))
                .onErrorMap(SecurityException.class,
                            e -> new ResponseStatusException(HttpStatus.FORBIDDEN, e.getMessage(), e));
    }

    /**
     * Updates a comment or reply written by the authenticated user.
     * {@code PATCH /api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}}
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param commentId comment ID to update
     * @param request updated comment content
     * @return the complete updated comment thread
     */
    @PatchMapping("/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}")
    public Mono<PullRequestCommentsDto.CommentThread> updateCommentByPullRequestId(
            @PathVariable int pullRequestId,
            @PathVariable int threadId,
            @PathVariable int commentId,
            @RequestBody UpdatePullRequestCommentRequest request) {
        if (pullRequestId < 1 || threadId < 1 || commentId < 1) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "pullRequestId, threadId and commentId must be positive");
        }
        if (StringUtils.isBlank(request.content())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "content must not be blank");
        }
        return pullRequestCommentService.updateCommentByPullRequestId(
                        pullRequestId, threadId, commentId, request.content())
                .onErrorMap(IllegalArgumentException.class,
                            e -> new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e))
                .onErrorMap(SecurityException.class,
                            e -> new ResponseStatusException(HttpStatus.FORBIDDEN, e.getMessage(), e));
    }

    /**
     * Adds the current user's like to a comment.
     * {@code PUT /api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}/like}
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param commentId comment ID
     * @param repositoryId Azure DevOps repository ID
     * @return the updated comment details
     */
    @PutMapping("/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}/like")
    public Mono<PullRequestCommentsDto.Comment> likeCommentByPullRequestId(
            @PathVariable int pullRequestId,
            @PathVariable int threadId,
            @PathVariable int commentId,
            @RequestParam String repositoryId) {
        if (pullRequestId < 1 || threadId < 1 || commentId < 1) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "pullRequestId, threadId and commentId must be positive");
        }
        if (StringUtils.isBlank(repositoryId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "repositoryId must not be blank");
        }
        return pullRequestCommentService.likeCommentByPullRequestId(
                        repositoryId, pullRequestId, threadId, commentId)
                .onErrorMap(IllegalArgumentException.class,
                            e -> new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e));
    }

    /**
     * Removes the current user's like from a comment.
     * {@code DELETE /api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}/like}
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param commentId comment ID
     * @param repositoryId Azure DevOps repository ID
     * @return the updated comment details
     */
    @DeleteMapping("/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}/like")
    public Mono<PullRequestCommentsDto.Comment> unlikeCommentByPullRequestId(
            @PathVariable int pullRequestId,
            @PathVariable int threadId,
            @PathVariable int commentId,
            @RequestParam String repositoryId) {
        if (pullRequestId < 1 || threadId < 1 || commentId < 1) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "pullRequestId, threadId and commentId must be positive");
        }
        if (StringUtils.isBlank(repositoryId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "repositoryId must not be blank");
        }
        return pullRequestCommentService.unlikeCommentByPullRequestId(
                        repositoryId, pullRequestId, threadId, commentId)
                .onErrorMap(IllegalArgumentException.class,
                            e -> new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e));
    }
}
