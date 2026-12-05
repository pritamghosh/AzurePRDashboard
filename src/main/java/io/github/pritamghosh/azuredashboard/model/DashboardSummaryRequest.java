package io.github.pritamghosh.azuredashboard.model;

/** Selects active, reviewer-assigned, and completed counts in the dashboard summary. */
public record DashboardSummaryRequest(
        boolean active,
        boolean assigned,
        boolean completed) {
}
