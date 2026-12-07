/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

/**
 * Selects which pull request categories to include in a dashboard summary.
 *
 * @param active    whether to include active pull requests created by the current user
 * @param assigned  whether to include active pull requests assigned to the current user for review
 * @param completed whether to include completed pull requests created by the current user
 */
public record DashboardSummaryRequest(
        boolean active,
        boolean assigned,
        boolean completed) {
}
