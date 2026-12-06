package io.github.pritamghosh.azuredashboard.model;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum PullRequestCommentStatus {
    ACTIVE(1),
    RESOLVED(2);

    private final int azureStatus;
}
