/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

/**
 * Request to change a comment thread's status.
 *
 * @param status target comment thread status
 */
public record UpdatePullRequestCommentStatusRequest(PullRequestCommentStatus status) {
}
