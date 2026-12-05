package io.github.pritamghosh.azuredashboard.model;

public record UiConfigDto(
        boolean repositoryGroupsEnabled,
        boolean completedPullRequestsEnabled) {
}
