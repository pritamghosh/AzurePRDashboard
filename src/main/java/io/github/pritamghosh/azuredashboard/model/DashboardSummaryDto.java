package io.github.pritamghosh.azuredashboard.model;

import java.time.Instant;

/**
 * Summary payload returned by GET /api/dashboard/summary.
 */
public record DashboardSummaryDto(
        int myActiveCount,
        int myCompletedCount,
        Instant completedSince,
        int reviewCount,
        Instant lastRefreshed) {
}
