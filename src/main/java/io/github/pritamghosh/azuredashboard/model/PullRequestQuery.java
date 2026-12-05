package io.github.pritamghosh.azuredashboard.model;

import java.time.Instant;

public record PullRequestQuery(
        Instant completedSince,
        Integer page,
        Integer pageSize) {
}
