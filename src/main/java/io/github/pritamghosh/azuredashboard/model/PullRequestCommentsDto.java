package io.github.pritamghosh.azuredashboard.model;

import java.util.List;

public record PullRequestCommentsDto(
        int totalComments,
        int activeThreads,
        int resolvedThreads,
        List<CommentThread> threads) {

    public record CommentThread(int id, String status, List<Comment> comments) {
    }

    public record Comment(
            int id,
            String content,
            String author,
            String authorImageUrl,
            Integer parentCommentId,
            boolean deleted,
            List<Comment> replies) {
    }
}
