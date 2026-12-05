package io.github.pritamghosh.azuredashboard.model;

public record AddPullRequestCommentRequest(
        int pullRequestId,
        Integer threadId,
        String content) {
}
