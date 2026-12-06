package io.github.pritamghosh.azuredashboard.model;

import java.util.List;

import lombok.Builder;

/**
 * Data Transfer Object for a Pull Request sent to the React frontend.
 */
@Builder
public record PullRequestDto(
        int id,
        String title,
        String repositoryName,
        String targetBranch,
        String status,
        String createdDate,
        String completedDate,
        String author,
        String url,
        String reviewerType,
        String group,
        MergeInfo mergeInfo) {

    public PullRequestDto {
        mergeInfo = mergeInfo == null ? MergeInfo.empty() : mergeInfo;
    }

    /**
     * Encapsulates merge readiness, the current user's vote, and auto-complete config.
     *
     * <p>mergeStatus values from Azure DevOps API:
     *   succeeded | conflicts | rejectedByPolicy | queued | notSet | failure
     *
     * <p>myVote values:
     *   Approved | ApprovedWithSuggestions | WaitingForAuthor | Rejected | NoVote
     *
     * @param autoCompleteTransitionWorkItems when true, linked work items are automatically closed
     *                                        on PR completion
     * @param reviewers all reviewers on this PR (required first, then optional)
     */
    public record MergeInfo(
            String mergeStatus,
            boolean readyToMerge,
            boolean draft,
            String myVote,
            String autoCompleteSetBy,
            String autoCompleteMergeStrategy,
            boolean autoCompleteDeleteSourceBranch,
            boolean autoCompleteTransitionWorkItems,
            List<ReviewerDto> reviewers) {

        public static MergeInfo empty() {
            return new MergeInfo("notSet", false, false, null, null, null, false, false, List.of());
        }
    }
}
