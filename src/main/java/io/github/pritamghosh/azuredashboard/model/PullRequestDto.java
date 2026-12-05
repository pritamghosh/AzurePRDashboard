package io.github.pritamghosh.azuredashboard.model;

import lombok.Getter;

import java.util.List;

/**
 * Data Transfer Object for a Pull Request sent to the React frontend.
 * Use the static {@code of()} factory methods to construct instances.
 */
@Getter
public class PullRequestDto {

    private int id;
    private String title;
    private String repositoryName;
    private String targetBranch;
    private String status;
    private String createdDate;
    private String completedDate;
    private String author;
    private String url;
    private String reviewerType;
    private String group;

    /**
     * Merge readiness, vote and auto-complete details.
     * Always populated — never null.
     */
    private MergeInfo mergeInfo;

    private PullRequestDto() {}

    // ── Factories ──────────────────────────────────────────────────────────

    public static PullRequestDto of(int id, String title, String repositoryName, String status,
                                    String createdDate, String author, String url) {
        return of(id, title, repositoryName, status, createdDate, author, url, null, null, MergeInfo.empty());
    }

    public static PullRequestDto of(int id, String title, String repositoryName, String status,
                                    String createdDate, String author, String url, String reviewerType) {
        return of(id, title, repositoryName, status, createdDate, author, url, reviewerType, null, MergeInfo.empty());
    }

    public static PullRequestDto of(int id, String title, String repositoryName, String status,
                                    String createdDate, String author, String url,
                                    String reviewerType, String group) {
        return of(id, title, repositoryName, status, createdDate, author, url, reviewerType, group, MergeInfo.empty());
    }

    public static PullRequestDto of(int id, String title, String repositoryName, String status,
                                    String createdDate, String author, String url,
                                    String reviewerType, String group, MergeInfo mergeInfo) {
        return of(id, title, repositoryName, status, createdDate, author, url,
                reviewerType, group, mergeInfo, null);
    }

    public static PullRequestDto of(int id, String title, String repositoryName, String status,
                                    String createdDate, String author, String url,
                                    String reviewerType, String group, MergeInfo mergeInfo,
                                    String completedDate) {
        return of(id, title, repositoryName, status, createdDate, author, url,
                reviewerType, group, mergeInfo, completedDate, null);
    }

    public static PullRequestDto of(int id, String title, String repositoryName, String status,
                                    String createdDate, String author, String url,
                                    String reviewerType, String group, MergeInfo mergeInfo,
                                    String completedDate, String targetBranch) {
        PullRequestDto dto = new PullRequestDto();
        dto.id = id;
        dto.title = title;
        dto.repositoryName = repositoryName;
        dto.targetBranch = targetBranch;
        dto.status = status;
        dto.createdDate = createdDate;
        dto.completedDate = completedDate;
        dto.author = author;
        dto.url = url;
        dto.reviewerType = reviewerType;
        dto.group = group;
        dto.mergeInfo = mergeInfo != null ? mergeInfo : MergeInfo.empty();
        return dto;
    }

    // ── Nested: MergeInfo ──────────────────────────────────────────────────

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
