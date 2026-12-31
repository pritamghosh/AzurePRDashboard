/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.client;

import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequest;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequestResponse;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequestThread;
import io.github.pritamghosh.azuredashboard.client.model.ConnectionData;
import io.github.pritamghosh.azuredashboard.config.AzureDevOpsProperties;
import io.github.pritamghosh.azuredashboard.model.IdentityDto;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentStatus;
import io.github.pritamghosh.azuredashboard.model.WorkItemDto;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriBuilder;
import reactor.core.publisher.Mono;

/**
 * Low-level client that communicates with the Azure DevOps REST API.
 *
 *<p>All methods return reactive types (Mono) so the service and controller
 * can compose requests without blocking threads.
 *
 *<p>User identity is resolved via the connectionData endpoint which works
 * with any valid PAT — no extra "User Profile" scope required.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AzureDevOpsClient {

    /** Name of the Azure DevOps API-version query parameter. */
    public static final String API_VERSION = "api-version";
    /** Fallback text used when Azure DevOps omits a display value. */
    public static final String UNKNOWN = "Unknown";
    /** Name of the IdentityPicker properties query parameter. */
    public static final String PROPERTIES = "properties";
    @Qualifier("azureDevOpsWebClient")
    private final WebClient azureClient;
    private final AzureDevOpsProperties props;

    // ── Identity ───────────────────────────────────────────────────────────

    /**
     * Fetches the authenticated user's identity via the connectionData endpoint.
     * Returns the full AuthenticatedUser so callers can access id + displayName
     * in a single API call.
     *
     * @return the authenticated Azure DevOps user
     */
    public Mono<ConnectionData.AuthenticatedUser> getCurrentUser() {
        return azureClient.get()
                .uri("/_apis/connectionData")
                .retrieve()
                .bodyToMono(ConnectionData.class)
                .map(ConnectionData::getAuthenticatedUser);
    }

    /**
     * Searches Azure DevOps identities through IdentityPicker without caching the results.
     *
     * @param query identity search text
     * @return matching identities
     */
    public Mono<List<IdentityDto>> searchAzureIdentities(String query) {
        String identityQuery = StringUtils.defaultString(query);
        return searchAzureIdentities(identityQuery, false);
    }

    private Mono<List<IdentityDto>> searchAzureIdentities(String query, boolean identityIdQuery) {
        return azureClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/_apis/IdentityPicker/Identities")
                        .queryParam(API_VERSION, props.getPolicyVersion())
                        .build())
                .bodyValue(new IdentityPickerSearchRequest(
                        query,
                        List.of("user"),
                        List.of("ims", "source"),
                        new IdentityPickerOptions(5, 40),
                        List.of("DisplayName", "Mail", "JobTitle", "Active", "SubjectDescriptor"),
                        identityIdQuery ? "uid" : null))
                .retrieve()
                .bodyToMono(IdentityPickerResponse.class)
                .map(response -> CollectionUtils.emptyIfNull(response.results).stream()
                        .filter(Objects::nonNull)
                        .flatMap(result -> CollectionUtils.emptyIfNull(result.getIdentities()).stream())
                        .map(this::toIdentityDto)
                        .filter(identity -> identityIdQuery || identity.active()
                                || Strings.CI.startsWith(identity.displayName(), query)
                                || Strings.CI.startsWith(identity.email(), query))
                        .toList());
    }

    /**
     * Looks up a single active Azure DevOps identity by its ID.
     *
     * @param id identity ID to find
     * @return the matching identity, or an empty result when no match is found
     */
    public Mono<IdentityDto> getAzureIdentityById(String id) {
        return searchAzureIdentities(id, true)
                .flatMap(identities -> Mono.justOrEmpty(identities.stream()
                                                                .filter(identity -> identity.id().equalsIgnoreCase(id))
                                                                .findFirst()));
    }

    /**
     * Returns the authenticated user's recently used active identities.
     *
     * @return the active identities from the user's common recent-identity list
     */
    public Mono<List<IdentityDto>> getMyRecentIdentities() {
        return azureClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/_apis/IdentityPicker/Identities/me/mru/common")
                        .queryParam("operationScopes", "ims")
                        .queryParam(PROPERTIES, "DisplayName")
                        .queryParam(PROPERTIES, "Active")
                        .queryParam(PROPERTIES, "JobTitle")
                        .queryParam(PROPERTIES, "Mail")
                        .queryParam(PROPERTIES, "SubjectDescriptor")
                        .queryParam(API_VERSION, props.getPolicyVersion())
                        .build())
                .retrieve()
                .bodyToMono(IdentityPickerResponse.class)
                .map(response -> CollectionUtils.emptyIfNull(response.mruIdentities).stream()
                        .filter(Objects::nonNull)
                        .map(this::toIdentityDto)
                        .filter(IdentityDto::active)
                        .toList());
    }

    private IdentityDto toIdentityDto(IdentityPickerIdentity identity) {
        return new IdentityDto(
                identity.localId(),
                identity.displayName(),
                identity.mail(),
                "https://dev.azure.com/%s/_apis/GraphProfile/MemberAvatars/%s".formatted(props.getOrganization(), identity.subjectDescriptor),
                identity.jobTitle(),
                BooleanUtils.toBoolean(identity.active()));
    }

    // ── Pull Requests — list ────────────────────────────────────────────────

    /**
     * Queries pull requests using a {@link PullRequestSearchCriteria} object.
     * All optional fields are only appended to the request when non-null.
     * API: GET /{project}/_apis/git/pullrequests
     *
     * @param criteria pull request search filters
     * @return matching pull requests
     */
    public Mono<List<AzurePullRequest>> getPullRequests(PullRequestSearchCriteria criteria) {
        return azureClient.get()
                .uri(uriBuilder -> buildListUri(uriBuilder, criteria))
                .retrieve()
                .bodyToMono(AzurePullRequestResponse.class)
                .map(r -> CollectionUtils.isEmpty(r.getValue())
                        ? List.of()
                        : r.getValue());
    }

    // ── Pull Requests — single ──────────────────────────────────────────────

    /**
     * Fetches a single pull request by its numeric ID.
     * API: GET /{project}/_apis/git/pullrequests/{pullRequestId}
     *
     *<p>Used for per-row refresh on the dashboard — only the selected PR is re-fetched.
     *
     * @param pullRequestId Azure DevOps pull request ID
     * @return the pull request
     */
    public Mono<AzurePullRequest> getPullRequestById(int pullRequestId) {
        return azureClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/pullrequests/{id}")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build(props.getProject(), pullRequestId))
                .retrieve()
                .bodyToMono(AzurePullRequest.class);
    }

    /**
     * Fetches comment threads for a pull request.
     * API: GET /{project}/_apis/git/repositories/{repoId}/pullRequests/{pullRequestId}/threads
     *
     * @param repositoryId Azure DevOps repository ID
     * @param pullRequestId Azure DevOps pull request ID
     * @return the pull request's comment threads
     */
    public Mono<List<AzurePullRequestThread>> getCommentThreadsByPullRequestId(
            String repositoryId,
            int pullRequestId) {
        return azureClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build(props.getProject(), repositoryId, pullRequestId))
                .retrieve()
                .bodyToMono(PullRequestThreadListResponse.class)
                .map(response -> CollectionUtils.isEmpty(response.getValue())
                        ? List.of()
                        : response.getValue());
    }

    /**
     * Adds a reply to an existing pull request comment thread.
     * API: POST /{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}/comments
     *
     * @param repositoryId Azure DevOps repository ID
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param parentCommentId ID of the root comment being replied to
     * @param content reply text
     * @return a publisher that completes when the reply is created
     */
    public Mono<Void> addReplyToCommentThread(
            String repositoryId,
            int pullRequestId,
            int threadId,
            int parentCommentId,
            String content) {
        return azureClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}/comments")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build(props.getProject(), repositoryId, pullRequestId, threadId))
                .bodyValue(new CreateCommentRequest(content, parentCommentId, 1))
                .retrieve()
                .toBodilessEntity()
                .then();
    }

    /**
     * Gets a complete pull request comment thread.
     * API: GET /{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}
     *
     * @param repositoryId Azure DevOps repository ID
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @return the complete comment thread
     */
    public Mono<AzurePullRequestThread> getCommentThreadById(
            String repositoryId,
            int pullRequestId,
            int threadId) {
        return azureClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build(props.getProject(), repositoryId, pullRequestId, threadId))
                .retrieve()
                .bodyToMono(AzurePullRequestThread.class);
    }

    /**
     * Creates a new top-level comment thread on a pull request.
     * API: POST /{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads
     *
     * @param repositoryId Azure DevOps repository ID
     * @param pullRequestId Azure DevOps pull request ID
     * @param content comment text
     * @return the newly created thread
     */
    public Mono<AzurePullRequestThread> createCommentThreadOnPullRequest(
            String repositoryId,
            int pullRequestId,
            String content) {
        return azureClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build(props.getProject(), repositoryId, pullRequestId))
                .bodyValue(new CreateThreadRequest(List.of(new CreateCommentRequest(content, 0, 1)), 1))
                .retrieve()
                .bodyToMono(AzurePullRequestThread.class);
    }

    /**
     * Deletes a comment from a pull request comment thread.
     * API: DELETE /{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}/comments/{commentId}
     *
     * @param repositoryId Azure DevOps repository ID
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param commentId comment ID to delete
     * @return a publisher that completes when the comment is deleted
     */
    public Mono<Void> deleteCommentFromThread(
            String repositoryId,
            int pullRequestId,
            int threadId,
            int commentId) {
        return azureClient.delete()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}"
                                + "/comments/{commentId}")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build(props.getProject(), repositoryId, pullRequestId, threadId, commentId))
                .retrieve()
                .toBodilessEntity()
                .then();
    }

    /**
     * Updates a comment in a pull request thread.
     * API: PATCH /{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}
     *      /comments/{commentId}
     *
     * @param repositoryId Azure DevOps repository ID
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param commentId comment ID to update
     * @param content updated comment text
     * @return a publisher that completes when the comment is updated
     */
    public Mono<Void> updateCommentInThread(
            String repositoryId,
            int pullRequestId,
            int threadId,
            int commentId,
            String content) {
        return azureClient.patch()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}"
                                + "/comments/{commentId}")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build(props.getProject(), repositoryId, pullRequestId, threadId, commentId))
                .bodyValue(new UpdateCommentRequest(content))
                .retrieve()
                .toBodilessEntity()
                .then();
    }

    /**
     * Adds a like to a pull request comment.
     * API: POST /{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}
     *      /comments/{commentId}/likes
     *
     * @param repositoryId Azure DevOps repository ID
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param commentId comment ID
     * @return a publisher that completes when the like is added
     */
    public Mono<Void> addLikeToComment(
            String repositoryId,
            int pullRequestId,
            int threadId,
            int commentId) {
        return executeCommentLikeRequest(
                azureClient::post, repositoryId, pullRequestId, threadId, commentId);
    }

    /**
     * Removes the authenticated user's like from a pull request comment.
     * API: DELETE /{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}
     *       /comments/{commentId}/likes
     *
     * @param repositoryId Azure DevOps repository ID
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param commentId comment ID
     * @return a publisher that completes when the like is removed
     */
    public Mono<Void> removeLikeFromComment(
            String repositoryId,
            int pullRequestId,
            int threadId,
            int commentId) {
        return executeCommentLikeRequest(
                azureClient::delete, repositoryId, pullRequestId, threadId, commentId);
    }

    private Mono<Void> executeCommentLikeRequest(
            Supplier<? extends WebClient.RequestHeadersUriSpec<?>> requestMethod,
            String repositoryId,
            int pullRequestId,
            int threadId,
            int commentId) {
        return requestMethod.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}"
                                + "/comments/{commentId}/likes")
                        .queryParam(API_VERSION, props.getPolicyVersion())
                        .build(props.getProject(), repositoryId, pullRequestId, threadId, commentId))
                .retrieve()
                .toBodilessEntity()
                .then();
    }

    /**
     * Gets an individual pull request comment after a like is changed.
     * API: GET /{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}
     *      /comments/{commentId}
     *
     * @param repositoryId Azure DevOps repository ID
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param commentId comment ID
     * @return the updated Azure DevOps comment
     */
    public Mono<AzurePullRequestThread.Comment> getCommentById(
            String repositoryId,
            int pullRequestId,
            int threadId,
            int commentId) {
        return azureClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}"
                                + "/comments/{commentId}")
                        .queryParam(API_VERSION, props.getPolicyVersion())
                        .build(props.getProject(), repositoryId, pullRequestId, threadId, commentId))
                .retrieve()
                .bodyToMono(AzurePullRequestThread.Comment.class);
    }

    /**
     * Marks a pull request comment thread as fixed.
     * API: PATCH /{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}
     *
     * @param repositoryId Azure DevOps repository ID
     * @param pullRequestId Azure DevOps pull request ID
     * @param threadId comment thread ID
     * @param status new thread status
     * @return a publisher that completes when the status is updated
     */
    public Mono<Void> updateCommentThreadStatus(
            String repositoryId,
            int pullRequestId,
            int threadId,
            PullRequestCommentStatus status) {
        return azureClient.patch()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build(props.getProject(), repositoryId, pullRequestId, threadId))
                .bodyValue(new UpdateThreadRequest(status.getAzureStatus()))
                .retrieve()
                .toBodilessEntity()
                .then();
    }

    /**
     * Returns work items linked to a pull request, including title, type and state.
     *
     *<p>Step 1: {@code GET /{project}/_apis/git/repositories/{repoId}/pullrequests/{prId}/workitems}
     * → linked work item IDs.
     * Step 2: {@code GET /_apis/wit/workItems?ids={ids}&fields=System.Title,System.WorkItemType,System.State}
     * → details for each ID in a single batch call.
     *
     *<p>The repository ID is required in the step-1 path — the shorter path returns 404.
     *
     * @param repositoryId Azure DevOps repository ID
     * @param pullRequestId Azure DevOps pull request ID
     * @return linked work items with their details
     */
    public Mono<List<WorkItemDto>> getWorkItemsByPullRequestId(String repositoryId, int pullRequestId) {
        return azureClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/repositories/{repoId}/pullrequests/{prId}/workitems")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build(props.getProject(), repositoryId, pullRequestId))
                .retrieve()
                .bodyToMono(PrWorkItemRefListResponse.class)
                .flatMap(refs -> {
                    if (CollectionUtils.isEmpty(refs.getValue())) {
                        return Mono.just(List.<WorkItemDto>of());
                    }
                    List<String> ids = refs.getValue().stream()
                            .map(r -> String.valueOf(r.getId()))
                            .toList();
                    return fetchWorkItemDetails(String.join(",", ids));
                })
                .doOnError(e -> log.error("[AzureDevOps] getWorkItems failed for PR {}: {}", pullRequestId, e.getMessage()))
                .onErrorReturn(List.of());
    }

    /**
     * Batch-fetches work item details by comma-separated IDs.
     */
    private Mono<List<WorkItemDto>> fetchWorkItemDetails(String ids) {
        return azureClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/_apis/wit/workItems")
                        .queryParam("ids", ids)
                        .queryParam("fields", "System.Title,System.WorkItemType,System.State")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build())
                .retrieve()
                .bodyToMono(WorkItemDetailListResponse.class)
                .map(response -> CollectionUtils.isEmpty(response.getValue())
                        ? List.<WorkItemDto>of()
                        : response.getValue().stream().map(this::toWorkItemDto).toList())
                .doOnError(e -> log.error("[AzureDevOps] fetchWorkItemDetails failed for ids={}: {}", ids, e.getMessage()))
                .onErrorReturn(List.of());
    }

    private WorkItemDto toWorkItemDto(WorkItemDetail detail) {
        WorkItemDetail.Fields f = detail.getFields();
        String title = Objects.toString(f == null ? null : f.getTitle(), UNKNOWN);
        String type = Objects.toString(f == null ? null : f.getWorkItemType(), UNKNOWN);
        String state = Objects.toString(f == null ? null : f.getState(), UNKNOWN);
        String url = "https://dev.azure.com/%s/%s/_workitems/edit/%d".formatted(
                props.getOrganization(), props.getProject(), detail.getId());
        return new WorkItemDto(detail.getId(), title, type, state, url);
    }

    // ── Work-item response types ────────────────────────────────────────────

    /**
     * Returns the GUID of the configured Azure DevOps project.
     * Cached in {@link io.github.pritamghosh.azuredashboard.context.CurrentUserContext}.
     * API: GET /_apis/projects/{project}
     *
     * @return the configured Azure DevOps project ID
     */
    public Mono<String> getProjectId() {
        return azureClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/_apis/projects/{project}")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build(props.getProject()))
                .retrieve()
                .bodyToMono(ProjectResponse.class)
                .map(ProjectResponse::getId);
    }

    /**
     * Returns all branch policy evaluation results for a pull request.
     *
     *<p>The artifactId is passed as a URI template variable ({artifactId}) so that
     * Spring's UriBuilder expands it and then encodes the special characters
     * (colons, slashes) correctly before the request is sent.
     *
     * @param projectId Azure DevOps project ID
     * @param pullRequestId Azure DevOps pull request ID
     * @return branch policy evaluation results
     */
    public Mono<List<PolicyEvaluation>> getPolicyEvaluations(String projectId, int pullRequestId) {
        String artifactId = "vstfs:///CodeReview/CodeReviewId/" + projectId + "/" + pullRequestId;
        return azureClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/policy/evaluations")
                        .queryParam("artifactId", "{artifactId}")
                        .queryParam(API_VERSION, props.getPolicyVersion())
                        .build(props.getProject(), artifactId))
                .retrieve()
                .bodyToMono(PolicyEvaluationListResponse.class)
                .map(r -> CollectionUtils.isEmpty(r.getValue())
                        ? List.<PolicyEvaluation>of()
                        : r.getValue())
                .doOnError(e -> log.error("[AzureDevOps] getPolicyEvaluations failed for PR {}: {}", pullRequestId, e.getMessage()))
                .onErrorReturn(List.of());
    }

    private URI buildListUri(UriBuilder b, PullRequestSearchCriteria c) {
        b.path("/{project}/_apis/git/pullrequests");

        if (c.getCreatorId() != null) {
            b.queryParam("searchCriteria.creatorId", c.getCreatorId());
        }
        if (c.getReviewerId() != null) {
            b.queryParam("searchCriteria.reviewerId", c.getReviewerId());
        }
        if (c.getRepositoryId() != null) {
            b.queryParam("searchCriteria.repositoryId", c.getRepositoryId());
        }
        if (c.getStatus() != null) {
            b.queryParam("searchCriteria.status", c.getStatus());
        }
        if (c.getTargetRefName() != null) {
            b.queryParam("searchCriteria.targetRefName", c.getTargetRefName());
        }
        if (c.getSourceRefName() != null) {
            b.queryParam("searchCriteria.sourceRefName", c.getSourceRefName());
        }
        if (c.getSourceRepositoryId() != null) {
            b.queryParam("searchCriteria.sourceRepositoryId", c.getSourceRepositoryId());
        }
        if (c.getQueryTimeRangeType() != null) {
            b.queryParam("searchCriteria.queryTimeRangeType", c.getQueryTimeRangeType());
        }
        if (c.getMinTime() != null) {
            b.queryParam("searchCriteria.minTime", c.getMinTime());
        }
        if (c.getTop() != null) {
            b.queryParam("$top", c.getTop());
        }
        if (c.getSkip() != null) {
            b.queryParam("$skip", c.getSkip());
        }
        if (c.getIncludeLinks() != null) {
            b.queryParam("searchCriteria.includeLinks", c.getIncludeLinks());
        }

        b.queryParam(API_VERSION, props.getApiVersion());
        return b.build(props.getProject());
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class PullRequestThreadListResponse {
        private List<AzurePullRequestThread> value;
    }

    private record CreateCommentRequest(String content, int parentCommentId, int commentType) {
    }

    private record UpdateCommentRequest(String content) {
    }

    private record CreateThreadRequest(List<CreateCommentRequest> comments, int status) {
    }

    private record UpdateThreadRequest(int status) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record IdentityPickerSearchRequest(
            String query,
            List<String> identityTypes,
            List<String> operationScopes,
            IdentityPickerOptions options,
            List<String> properties,
            String queryTypeHint) {
    }

    private record IdentityPickerOptions(
            @JsonProperty("MinResults") int minResults,
            @JsonProperty("MaxResults") int maxResults) {
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class IdentityPickerResponse {
        private List<IdentityPickerResult> results;
        private List<IdentityPickerIdentity> mruIdentities;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class IdentityPickerResult {
        private List<IdentityPickerIdentity> identities;
    }

    @Builder
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record IdentityPickerIdentity(
            String entityId,
            String entityType,
            String originDirectory,
            String originId,
            String localDirectory,
            String localId,
            String displayName,
            String scopeName,
            String samAccountName,
            Boolean active,
            String subjectDescriptor,
            String department,
            String jobTitle,
            String mail,
            String mailNickname,
            String physicalDeliveryOfficeName,
            String signInAddress,
            String surname,
            Boolean guest,
            String telephoneNumber,
            String description,
            Boolean isMru) {
    }

    /**
     * Wrapper for the PR → work-item refs endpoint.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class PrWorkItemRefListResponse {
        private List<PrWorkItemRef> value;
    }

    // ── Project ─────────────────────────────────────────────────────────────

    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class PrWorkItemRef {
        private int id;
    }

    /**
     * Wrapper for the work-items batch endpoint.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class WorkItemDetailListResponse {
        private List<WorkItemDetail> value;
    }

    // ── Policy Evaluations ──────────────────────────────────────────────────

    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class WorkItemDetail {
        private int id;
        private Fields fields;

        /**
         * Subset of Azure DevOps work item fields returned by the batch lookup.
         */
        @Getter
        @Setter
        @NoArgsConstructor
        @JsonIgnoreProperties(ignoreUnknown = true)
        public static class Fields {
            @JsonProperty("System.Title")
            private String title;
            @JsonProperty("System.WorkItemType")
            private String workItemType;
            @JsonProperty("System.State")
            private String state;
        }
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class ProjectResponse {
        private String id;
    }

    /**
     * Nested types for the policy/evaluations response.
     */
    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PolicyEvaluation {
        /**
         * Top-level policy type — present in most API versions.
         */
        private PolicyType policyType;
        /** Azure DevOps status: {@code approved}, {@code rejected}, {@code running}, {@code queued}, {@code notApplicable}, or {@code broken}. */
        private String status;
        /**
         * Full policy configuration object.
         * {@code isBlocking} and the fallback {@code type.displayName} live here.
         */
        private Configuration configuration;

        /**
         * Returns true when the policy is configured as blocking (i.e. a non-approved
         * status prevents the PR from being merged).
         * Reads from {@code configuration.isBlocking} — where Azure DevOps actually places it.
         *
         * @return whether the policy blocks merging
         */
        public boolean isBlocking() {
            return configuration != null && configuration.isBlocking();
        }

        /**
         * Azure DevOps policy type metadata used to display a policy name.
         */
        @Getter
        @Setter
        @NoArgsConstructor
        @JsonIgnoreProperties(ignoreUnknown = true)
        public static class PolicyType {
            private String displayName;
        }

        /**
         * Subset of the {@code configuration} object returned by the policy/evaluations API.
         * {@code isBlocking} is stored here, not at the evaluation root level.
         */
        @Getter
        @Setter
        @NoArgsConstructor
        @JsonIgnoreProperties(ignoreUnknown = true)
        public static class Configuration {
            /**
             * Field is named {@code blocking} so Lombok generates {@code isBlocking()} /
             * {@code setBlocking()} — Jackson maps the JSON key {@code "isBlocking"} via
             * {@code @JsonProperty}.
             */
            @JsonProperty("isBlocking")
            private boolean blocking;
            /**
             * Fallback source for the policy display name.
             */
            private PolicyType type;
        }
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class PolicyEvaluationListResponse {
        private List<PolicyEvaluation> value;
        private int count;
    }
}
