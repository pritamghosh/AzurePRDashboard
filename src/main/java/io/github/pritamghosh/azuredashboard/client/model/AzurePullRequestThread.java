/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.client.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * Azure DevOps comment thread and its comments for a pull request.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class AzurePullRequestThread {

    private int id;
    private String status;
    private List<Comment> comments;
    private Map<String, AzurePullRequest.Identity> identities;

    /**
     * A comment or reply contained in a thread.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Comment {
        private int id;
        private Integer parentCommentId;
        private Instant publishedDate;
        private String commentType;
        private String content;
        private AzurePullRequest.Identity author;
        private List<AzurePullRequest.Identity> usersLiked;
        @JsonProperty("isDeleted")
        private boolean deleted;
    }
}
