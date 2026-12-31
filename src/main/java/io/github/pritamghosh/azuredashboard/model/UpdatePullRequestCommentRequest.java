/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

/**
 * Request to update an existing pull request comment.
 *
 * @param content updated comment text
 */
public record UpdatePullRequestCommentRequest(String content) {
}
