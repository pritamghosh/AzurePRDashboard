/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

/**
 * Request to create a pull request comment or reply to a comment thread.
 *
 * @param pullRequestId ID of the pull request receiving the comment
 * @param threadId      existing thread ID for a reply, or {@code null} to start a thread
 * @param content       comment text
 */
public record AddPullRequestCommentRequest(
        int pullRequestId,
        Integer threadId,
        String content) {
}
