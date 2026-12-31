/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

import java.util.List;

import lombok.Builder;

/**
 * Pull request details sent to the dashboard frontend.
 *
 * @param id             Azure DevOps pull request ID
 * @param title          pull request title
 * @param repositoryName repository display name
 * @param repositoryId   Azure DevOps repository ID
 * @param targetBranch   target branch name
 * @param status         pull request status
 * @param createdDate    creation timestamp
 * @param completedDate  completion timestamp, when available
 * @param author         pull request author's display name
 * @param url            browser URL for the pull request
 * @param reviewerType   relationship between the current user and the pull request
 * @param group          configured repository group name, when applicable
 * @param mergeInfo      merge readiness, vote, reviewer, and auto-complete details
 */
@Builder
public record PullRequestDto(
        int id,
        String title,
        String repositoryName,
        String repositoryId,
        String targetBranch,
        String status,
        String createdDate,
        String completedDate,
        String author,
        String url,
        String reviewerType,
        String group,
        MergeInfo mergeInfo) {

    /**
     * Replaces a missing merge summary with an empty value.
     */
    public PullRequestDto {
        mergeInfo = mergeInfo == null ? MergeInfo.empty() : mergeInfo;
    }

    /**
     * Encapsulates merge readiness, the current user's vote, and auto-complete config.
     *
     *<p>mergeStatus values from Azure DevOps API:
     * succeeded | conflicts | rejectedByPolicy | queued | notSet | failure
     *
     *<p>myVote values:
     * Approved | ApprovedWithSuggestions | WaitingForAuthor | Rejected | NoVote
     *
     * @param mergeStatus                     Azure DevOps merge status
     * @param readyToMerge                    whether policy and reviewer checks allow merging
     * @param draft                           whether the pull request is a draft
     * @param myVote                          current user's reviewer vote, when available
     * @param autoCompleteSetBy               display name of the user who configured auto-complete
     * @param autoCompleteMergeStrategy       configured merge strategy
     * @param autoCompleteDeleteSourceBranch  whether auto-complete deletes the source branch
     * @param autoCompleteTransitionWorkItems when true, linked work items are automatically closed
     *                                        on PR completion
     * @param reviewers                       all reviewers on this PR (required first, then optional)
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

        /**
         * Creates an empty merge summary with no current-user vote or reviewers.
         *
         * @return default merge details indicating that merge status is not set
         */
        public static MergeInfo empty() {
            return new MergeInfo("notSet", false, false, null, null, null, false, false, List.of());
        }
    }
}
