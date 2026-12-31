/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.client.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.Strings;

/**
 * Represents a single Pull Request from the Azure DevOps Git API response.
 */
@Getter
@Setter
@NoArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class AzurePullRequest {

    private int pullRequestId;
    private String title;
    private String status;
    private String targetRefName;
    private String creationDate;
    private String closedDate;
    private String mergeStatus;   // succeeded | conflicts | rejectedByPolicy | queued | notSet | failure
    @JsonAlias("isDraft")
    private boolean draft;
    private Repository repository;
    private Identity createdBy;
    private Identity closedBy;
    private Identity autoCompleteSetBy;
    private List<Reviewer> reviewers;
    private CompletionOptions completionOptions;

    /**
     * Field-level @JsonProperty required for Jackson to deserialise "_links".
     */
    @JsonProperty("_links")
    private Links links;

    // ── Helper methods ──────────────────────────────────────────────────────

    /**
     * Returns {@code true} when the Azure DevOps merge-status is
     * {@code "rejectedByPolicy"}, indicating at least one branch policy
     * is actively blocking the merge.
     *
     * @return whether a branch policy is actively blocking the merge
     */
    public boolean isRejectedByPolicy() {
        return Strings.CI.equals("rejectedByPolicy", mergeStatus);
    }

    /**
     * Returns {@code true} when the PR has at least one <em>required</em>
     * reviewer who has not yet approved (vote ≠ 10).
     *
     *<p>A vote of {@code 10} means "Approved"; any other value (including
     * {@code 0} = NoVote, {@code -5} = WaitingForAuthor, {@code -10} = Rejected)
     * means the requirement is unresolved.
     *
     * @return whether a required reviewer has not approved
     */
    public boolean hasUnresolvedRequiredReviewers() {
        if (CollectionUtils.isEmpty(reviewers)) {
            return false;
        }
        return reviewers.stream()
                .anyMatch(r -> r.isRequired() && r.getVote() != 10);
    }

    // ── Nested types ───────────────────────────────────────────────────────

    /**
     * Repository metadata associated with a pull request.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Repository {
        private String name;
        private String id;
        /**
         * The project that owns this repository — provides the project GUID.
         */
        private ProjectDetails project;
    }

    /**
     * Lightweight project reference carrying the GUID and display name.
     *
     * @param id   project GUID
     * @param name project display name
     */
    public record ProjectDetails(String id, String name) {
    }

    /**
     * User or service identity embedded in an Azure DevOps response.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Identity {
        private String displayName;
        private String id;
        private String uniqueName;
        private String imageUrl;
    }

    /**
     * Azure DevOps reviewer details, including required status and vote.
     * Vote values: 10=Approved, 5=ApprovedWithSuggestions, 0=NoVote, -5=WaitingForAuthor, -10=Rejected.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Reviewer {
        private String id;
        private String displayName;
        private String uniqueName;
        private String imageUrl;
        @JsonAlias("isRequired")
        private boolean required;
        private boolean hasDeclined;
        @JsonAlias("isFlagged")
        private boolean flagged;
        private int vote;
    }

    /**
     * Merge completion options set when auto-complete is configured.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CompletionOptions {
        private boolean deleteSourceBranch;
        private boolean squashMerge;
        /**
         * Supported merge strategies: {@code noFastForward}, {@code squash}, {@code rebase}, and {@code rebaseMerge}.
         */
        private String mergeStrategy;
        /**
         * When true, linked work items are automatically closed on PR completion.
         */
        private boolean transitionWorkItems;
    }

    /**
     * Link collection returned with an Azure DevOps pull request.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class Links {
        private HrefData web;
    }

    /**
     * A URL value in the Azure DevOps link collection.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class HrefData {
        private String href;
    }
}
