/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

import java.time.Instant;

/**
 * Pull request counts and refresh metadata returned by {@code GET /api/dashboard/summary}.
 *
 * @param myActiveCount    active pull requests created by the authenticated user
 * @param myCompletedCount completed pull requests created within the configured lookback period
 * @param completedSince   start of the completed pull request lookback period
 * @param reviewCount      active pull requests assigned to the authenticated user for review
 * @param lastRefreshed    time at which the counts were collected
 */
public record DashboardSummaryDto(
        int myActiveCount,
        int myCompletedCount,
        Instant completedSince,
        int reviewCount,
        Instant lastRefreshed) {
}
