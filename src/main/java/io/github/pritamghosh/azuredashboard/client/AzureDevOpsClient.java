package io.github.pritamghosh.azuredashboard.client;

import java.net.URI;
import java.util.List;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequest;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequestResponse;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequestThread;
import io.github.pritamghosh.azuredashboard.client.model.ConnectionData;
import io.github.pritamghosh.azuredashboard.config.AzureDevOpsProperties;
import io.github.pritamghosh.azuredashboard.context.IdentityMapContext;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentStatus;
import io.github.pritamghosh.azuredashboard.model.WorkItemDto;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriBuilder;
import reactor.core.publisher.Mono;

/**
 * Low-level client that communicates with the Azure DevOps REST API.
 *
 * <p>All methods return reactive types (Mono) so the service and controller
 * can compose requests without blocking threads.
 *
 * <p>User identity is resolved via the connectionData endpoint which works
 * with any valid PAT — no extra "User Profile" scope required.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AzureDevOpsClient {
    
    public static final String API_VERSION = "api-version";
    public static final String UNKNOWN = "Unknown";
    @Qualifier("azureDevOpsWebClient")
    private final WebClient azureClient;
    private final AzureDevOpsProperties props;
    private final IdentityMapContext identityMapContext;

    // ── Identity ───────────────────────────────────────────────────────────

    /**
     * Fetches the authenticated user's identity via the connectionData endpoint.
     * Returns the full AuthenticatedUser so callers can access id + displayName
     * in a single API call.
     */
    public Mono<ConnectionData.AuthenticatedUser> getCurrentUser() {
        return azureClient.get()
                .uri("/_apis/connectionData")
                .retrieve()
                .bodyToMono(ConnectionData.class)
                .map(ConnectionData::getAuthenticatedUser)
                .doOnNext(user -> identityMapContext.updateIdentity(
                        user.getId(),
                        user.getProviderDisplayName(),
                        user.getUniqueName(),
                        user.getImageUrl()));
    }

    // ── Pull Requests — list ────────────────────────────────────────────────

    /**
     * Queries pull requests using a {@link PullRequestSearchCriteria} object.
     * All optional fields are only appended to the request when non-null.
     * API: GET /{project}/_apis/git/pullrequests
     */
    public Mono<List<AzurePullRequest>> getPullRequests(PullRequestSearchCriteria criteria) {
        return azureClient.get()
                .uri(uriBuilder -> buildListUri(uriBuilder, criteria))
                .retrieve()
                .bodyToMono(AzurePullRequestResponse.class)
                .map(r -> CollectionUtils.isEmpty(r.getValue())
                        ? List.<AzurePullRequest>of()
                        : r.getValue())
                .doOnNext(identityMapContext::enqueuePullRequests);
    }

    // ── Pull Requests — single ──────────────────────────────────────────────

    /**
     * Fetches a single pull request by its numeric ID.
     * API: GET /{project}/_apis/git/pullrequests/{pullRequestId}
     *
     * <p>Used for per-row refresh on the dashboard — only the selected PR is re-fetched.
     */
    public Mono<AzurePullRequest> getPullRequestById(int pullRequestId) {
        return azureClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/pullrequests/{id}")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build(props.getProject(), pullRequestId))
                .retrieve()
                .bodyToMono(AzurePullRequest.class)
                .doOnNext(pullRequest -> identityMapContext.enqueuePullRequests(List.of(pullRequest)));
    }

    /**
     * Fetches comment threads for a pull request.
     * API: GET /{project}/_apis/git/repositories/{repoId}/pullRequests/{pullRequestId}/threads
     */
    public Mono<List<AzurePullRequestThread>> getPullRequestThreads(String repositoryId, int pullRequestId) {
        return azureClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build(props.getProject(), repositoryId, pullRequestId))
                .retrieve()
                .bodyToMono(PullRequestThreadListResponse.class)
                .map(response -> CollectionUtils.isEmpty(response.getValue())
                        ? List.<AzurePullRequestThread>of()
                        : response.getValue())
                .doOnNext(identityMapContext::enqueueThreads);
    }

    /**
     * Adds a reply to an existing pull request comment thread.
     * API: POST /{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}/comments
     */
    public Mono<Void> addPullRequestComment(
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
     * Creates a new top-level comment thread on a pull request.
     * API: POST /{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads
     */
    public Mono<Void> createPullRequestComment(String repositoryId, int pullRequestId, String content) {
        return azureClient.post()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads")
                        .queryParam(API_VERSION, props.getApiVersion())
                        .build(props.getProject(), repositoryId, pullRequestId))
                .bodyValue(new CreateThreadRequest(List.of(new CreateCommentRequest(content, 0, 1)), 1))
                .retrieve()
                .toBodilessEntity()
                .then();
    }

    /**
     * Marks a pull request comment thread as fixed.
     * API: PATCH /{project}/_apis/git/repositories/{repoId}/pullRequests/{prId}/threads/{threadId}
     */
    public Mono<Void> updatePullRequestThreadStatus(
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
     * <p>Step 1: GET /{project}/_apis/git/repositories/{repoId}/pullrequests/{prId}/workitems
     *         → linked work item IDs.
     * Step 2: GET /_apis/wit/workItems?ids={ids}&fields=System.Title,System.WorkItemType,System.State
     *         → details for each ID in a single batch call.
     *
     * <p>The repository ID is required in the step-1 path — the shorter path returns 404.
     */
    public Mono<List<WorkItemDto>> getWorkItems(String repositoryId, int pullRequestId) {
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

    /** Batch-fetches work item details by comma-separated IDs. */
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
        String url   = "https://dev.azure.com/%s/%s/_workitems/edit/%d".formatted(
                props.getOrganization(), props.getProject(), detail.getId());
        return new WorkItemDto(detail.getId(), title, type, state, url);
    }

    // ── Work-item response types ────────────────────────────────────────────

    @Getter @Setter @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class PullRequestThreadListResponse {
        private List<AzurePullRequestThread> value;
    }

    private record CreateCommentRequest(String content, int parentCommentId, int commentType) {
    }

    private record CreateThreadRequest(List<CreateCommentRequest> comments, int status) {
    }

    private record UpdateThreadRequest(int status) {
    }

    /** Wrapper for the PR → work-item refs endpoint. */
    @Getter @Setter @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class PrWorkItemRefListResponse {
        private List<PrWorkItemRef> value;
    }

    @Getter @Setter @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class PrWorkItemRef {
        private int id;
    }

    /** Wrapper for the work-items batch endpoint. */
    @Getter @Setter @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class WorkItemDetailListResponse {
        private List<WorkItemDetail> value;
    }

    @Getter @Setter @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class WorkItemDetail {
        private int id;
        private Fields fields;

        @Getter @Setter @NoArgsConstructor
        @JsonIgnoreProperties(ignoreUnknown = true)
        public static class Fields {
            @JsonProperty("System.Title")        private String title;
            @JsonProperty("System.WorkItemType") private String workItemType;
            @JsonProperty("System.State")        private String state;
        }
    }

    // ── Project ─────────────────────────────────────────────────────────────

    /**
     * Returns the GUID of the configured Azure DevOps project.
     * Cached in {@link io.github.pritamghosh.azuredashboard.context.CurrentUserContext}.
     * API: GET /_apis/projects/{project}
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

    @Getter @Setter @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class ProjectResponse {
        private String id;
    }

    // ── Policy Evaluations ──────────────────────────────────────────────────

    /**
     * Returns all branch policy evaluation results for a pull request.
     *
     * <p>API: GET /{project}/_apis/policy/evaluations
     *      ?artifactId=vstfs:///CodeReview/CodeReviewId/{projectId}/{pullRequestId}
     *
     * <p>The artifactId is passed as a URI template variable ({artifactId}) so that
     * Spring's UriBuilder expands it and then encodes the special characters
     * (colons, slashes) correctly before the request is sent.
     */
    public Mono<List<PolicyEvaluation>> getPolicyEvaluations(String projectId, int pullRequestId) {
        String artifactId = "vstfs:///CodeReview/CodeReviewId/" + projectId + "/" + pullRequestId;
        return azureClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path("/{project}/_apis/policy/evaluations")
                        .queryParam("artifactId", "{artifactId}")
                        .queryParam(API_VERSION, props.getPolicyApiVersion())
                        .build(props.getProject(), artifactId))
                .retrieve()
                .bodyToMono(PolicyEvaluationListResponse.class)
                .map(r -> CollectionUtils.isEmpty(r.getValue())
                        ? List.<PolicyEvaluation>of()
                        : r.getValue())
                .doOnError(e -> log.error("[AzureDevOps] getPolicyEvaluations failed for PR {}: {}", pullRequestId, e.getMessage()))
                .onErrorReturn(List.<PolicyEvaluation>of());
    }

    /** Nested types for the policy/evaluations response. */
    @Getter @Setter @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PolicyEvaluation {
        /** Top-level policy type — present in most API versions. */
        private PolicyType policyType;
        /** approved | rejected | running | queued | notApplicable | broken */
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
         */
        public boolean isBlocking() {
            return configuration != null && configuration.isBlocking();
        }

        @Getter @Setter @NoArgsConstructor
        @JsonIgnoreProperties(ignoreUnknown = true)
        public static class PolicyType {
            private String displayName;
        }

        /**
         * Subset of the {@code configuration} object returned by the policy/evaluations API.
         * {@code isBlocking} is stored here, not at the evaluation root level.
         */
        @Getter @Setter @NoArgsConstructor
        @JsonIgnoreProperties(ignoreUnknown = true)
        public static class Configuration {
            /**
             * Field is named {@code blocking} so Lombok generates {@code isBlocking()} /
             * {@code setBlocking()} — Jackson maps the JSON key {@code "isBlocking"} via
             * {@code @JsonProperty}.
             */
            @JsonProperty("isBlocking")
            private boolean blocking;
            /** Fallback source for the policy display name. */
            private PolicyType type;
        }
    }

    @Getter @Setter @NoArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class PolicyEvaluationListResponse {
        private List<PolicyEvaluation> value;
        private int count;
    }

    // ── Private URI builder ─────────────────────────────────────────────────

    private URI buildListUri(UriBuilder b, PullRequestSearchCriteria c) {
        b.path("/{project}/_apis/git/pullrequests");

        if (c.getCreatorId()          != null) b.queryParam("searchCriteria.creatorId",          c.getCreatorId());
        if (c.getReviewerId()         != null) b.queryParam("searchCriteria.reviewerId",         c.getReviewerId());
        if (c.getRepositoryId()       != null) b.queryParam("searchCriteria.repositoryId",       c.getRepositoryId());
        if (c.getStatus()             != null) b.queryParam("searchCriteria.status",             c.getStatus());
        if (c.getTargetRefName()      != null) b.queryParam("searchCriteria.targetRefName",      c.getTargetRefName());
        if (c.getSourceRefName()      != null) b.queryParam("searchCriteria.sourceRefName",      c.getSourceRefName());
        if (c.getSourceRepositoryId() != null) b.queryParam("searchCriteria.sourceRepositoryId", c.getSourceRepositoryId());
        if (c.getQueryTimeRangeType() != null) b.queryParam("searchCriteria.queryTimeRangeType", c.getQueryTimeRangeType());
        if (c.getMinTime()            != null) b.queryParam("searchCriteria.minTime",            c.getMinTime());
        if (c.getTop()                != null) b.queryParam("$top",                              c.getTop());
        if (c.getSkip()               != null) b.queryParam("$skip",                             c.getSkip());
        if (c.getIncludeLinks()       != null) b.queryParam("searchCriteria.includeLinks",       c.getIncludeLinks());

        b.queryParam(API_VERSION, props.getApiVersion());
        return b.build(props.getProject());
    }
}
