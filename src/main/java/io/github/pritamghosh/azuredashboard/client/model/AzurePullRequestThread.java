package io.github.pritamghosh.azuredashboard.client.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;
import java.util.Map;

@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class AzurePullRequestThread {

    private int id;
    private String status;
    private List<Comment> comments;
    private Map<String, AzurePullRequest.Identity> identities;

    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Comment {
        private int id;
        private Integer parentCommentId;
        private String commentType;
        private String content;
        private AzurePullRequest.Identity author;
        @JsonProperty("isDeleted")
        private boolean deleted;
    }
}
