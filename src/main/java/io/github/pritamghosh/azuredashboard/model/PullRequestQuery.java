/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

import java.time.Instant;

/**
 * Criteria for retrieving a page of completed pull requests.
 *
 * @param completedSince inclusive lower bound for the completion timestamp
 * @param page           one-based page number
 * @param pageSize       maximum number of results in the page
 */
public record PullRequestQuery(
        Instant completedSince,
        Integer page,
        Integer pageSize) {
}
