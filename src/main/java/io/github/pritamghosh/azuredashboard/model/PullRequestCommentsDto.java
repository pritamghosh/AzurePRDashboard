/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

import java.time.Instant;
import java.util.List;

/**
 * Comment threads and summary counts for a pull request.
 *
 * @param totalComments   number of comments and replies across all returned threads
 * @param activeThreads   number of active threads
 * @param resolvedThreads number of resolved threads
 * @param threads         comment threads and their comments
 */
public record PullRequestCommentsDto(
        int totalComments,
        int activeThreads,
        int resolvedThreads,
        List<CommentThread> threads) {

    /**
     * A pull request comment thread.
     *
     * @param id       Azure DevOps thread ID
     * @param status   current thread status
     * @param comments comments and replies in the thread
     */
    public record CommentThread(int id, String status, List<Comment> comments) {
    }

    /**
     * A pull request comment or reply.
     *
     * @param id              Azure DevOps comment ID
     * @param content         comment text
     * @param author          display name of the comment author
     * @param authorId        Azure DevOps identity ID of the author, when available
     * @param authorImageUrl  profile image URL of the author, when available
     * @param publishedDate   comment creation timestamp
     * @param parentCommentId parent comment ID for a reply, or {@code null} for a root comment
     * @param deleted         whether the comment was deleted
     * @param likedByCurrentUser whether the authenticated user liked the comment
     * @param likeCount       number of users who liked the comment
     * @param replies         replies to this comment
     */
    public record Comment(
            int id,
            String content,
            String author,
            String authorId,
            String authorImageUrl,
            Instant publishedDate,
            Integer parentCommentId,
            boolean deleted,
            boolean likedByCurrentUser,
            int likeCount,
            List<Comment> replies) {
    }
}
