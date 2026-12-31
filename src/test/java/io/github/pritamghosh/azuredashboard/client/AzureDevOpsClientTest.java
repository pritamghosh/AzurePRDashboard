package io.github.pritamghosh.azuredashboard.client;

import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequest;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequestThread;
import io.github.pritamghosh.azuredashboard.config.AzureDevOpsProperties;
import io.github.pritamghosh.azuredashboard.model.IdentityDto;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentStatus;
import io.github.pritamghosh.azuredashboard.model.WorkItemDto;

import java.io.IOException;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Stream;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("AzureDevOpsClient Tests")
class AzureDevOpsClientTest {

    private static final String REPOSITORY = "repo-guid";
    private static final String THREADS_PATH =
            "/my-project/_apis/git/repositories/repo-guid/pullRequests/42/threads";
    private static final String THREAD_PATH = THREADS_PATH + "/7";

    private MockWebServer server;
    private AzureDevOpsClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();

        AzureDevOpsProperties props = new AzureDevOpsProperties();
        props.setOrganization("my-org");
        props.setProject("my-project");
        client = new AzureDevOpsClient(
                WebClient.builder().baseUrl("http://" + server.getHostName() + ":" + server.getPort()).build(),
                props);
    }

    @AfterEach
    void tearDown() throws IOException {
        server.shutdown();
    }

    @Nested
    @DisplayName("Identity and project")
    class Identity {

        @Test
        @DisplayName("Should return the authenticated user")
        void testGetCurrentUser_ReturnsUser() throws InterruptedException {
            enqueueJson("""
                    {"authenticatedUser": {"id": "user-1", "providerDisplayName": "Jane"}}
                    """);

            StepVerifier.create(client.getCurrentUser())
                    .assertNext(user -> {
                        assertThat(user.getId()).isEqualTo("user-1");
                        assertThat(user.getProviderDisplayName()).isEqualTo("Jane");
                    })
                    .verifyComplete();

            assertRequest("GET", "/_apis/connectionData");
        }

        @Test
        @DisplayName("Should return the project ID")
        void testGetProjectId_ReturnsId() throws InterruptedException {
            enqueueJson("""
                    {"id": "project-guid"}
                    """);

            StepVerifier.create(client.getProjectId())
                    .expectNext("project-guid")
                    .verifyComplete();

            assertRequest("GET", "/_apis/projects/my-project?api-version=7.1");
        }

        @Test
        @DisplayName("Should keep active or prefix-matching identities and map them")
        void testSearchAzureIdentities_FiltersAndMaps() throws InterruptedException {
            enqueueJson("""
                    {"results": [null, {"identities": [
                      {"localId": "1", "displayName": "Zed", "mail": "zed@x.com", "active": true,
                       "subjectDescriptor": "aad.1", "jobTitle": "Dev"},
                      {"localId": "2", "displayName": "Janet", "active": false},
                      {"localId": "3", "displayName": "Other", "mail": "jan@x.com"},
                      {"localId": "4", "displayName": "Bob", "mail": "bob@x.com", "active": false}
                    ]}]}
                    """);

            StepVerifier.create(client.searchAzureIdentities("jan"))
                    .assertNext(identities -> {
                        assertThat(identities).extracting(IdentityDto::id).containsExactly("1", "2", "3");
                        assertThat(identities.getFirst()).isEqualTo(new IdentityDto("1", "Zed", "zed@x.com",
                                "https://dev.azure.com/my-org/_apis/GraphProfile/MemberAvatars/aad.1", "Dev", true));
                    })
                    .verifyComplete();

            RecordedRequest request = assertRequest(
                    "POST", "/_apis/IdentityPicker/Identities?api-version=7.1-preview.1");
            assertThat(request.getBody().readUtf8())
                    .contains("\"query\":\"jan\"", "\"MinResults\":5", "\"MaxResults\":40")
                    .doesNotContain("queryTypeHint");
        }

        @Test
        @DisplayName("Should send a blank query and return nothing when there are no results")
        void testSearchAzureIdentitiesWithNullQuery_ReturnsEmptyList() throws InterruptedException {
            enqueueJson("{}");

            StepVerifier.create(client.searchAzureIdentities(null))
                    .assertNext(identities -> assertThat(identities).isEmpty())
                    .verifyComplete();

            assertThat(takeRequest().getBody().readUtf8()).contains("\"query\":\"\"");
        }

        @Test
        @DisplayName("Should find an identity by ID ignoring case")
        void testGetAzureIdentityById_ReturnsMatch() throws InterruptedException {
            enqueueJson("""
                    {"results": [{"identities": [
                      {"localId": "other", "displayName": "A"},
                      {"localId": "ABC", "displayName": "B"}
                    ]}]}
                    """);

            StepVerifier.create(client.getAzureIdentityById("abc"))
                    .assertNext(identity -> assertThat(identity.displayName()).isEqualTo("B"))
                    .verifyComplete();

            assertThat(takeRequest().getBody().readUtf8()).contains("\"queryTypeHint\":\"uid\"");
        }

        @Test
        @DisplayName("Should complete empty when no identity matches the ID")
        void testGetAzureIdentityByIdWithoutMatch_CompletesEmpty() {
            enqueueJson("""
                    {"results": []}
                    """);

            StepVerifier.create(client.getAzureIdentityById("abc")).verifyComplete();
        }

        @Test
        @DisplayName("Should return only active recent identities")
        void testGetMyRecentIdentities_ReturnsActiveOnly() throws InterruptedException {
            enqueueJson("""
                    {"mruIdentities": [null,
                      {"localId": "1", "displayName": "A", "active": true},
                      {"localId": "2", "displayName": "B", "active": false}
                    ]}
                    """);

            StepVerifier.create(client.getMyRecentIdentities())
                    .assertNext(identities -> assertThat(identities).extracting(IdentityDto::id)
                            .containsExactly("1"))
                    .verifyComplete();

            RecordedRequest request = takeRequest();
            assertThat(request.getRequestUrl().encodedPath())
                    .isEqualTo("/_apis/IdentityPicker/Identities/me/mru/common");
            assertThat(request.getRequestUrl().queryParameterValues("properties"))
                    .containsExactly("DisplayName", "Active", "JobTitle", "Mail", "SubjectDescriptor");
        }
    }

    @Nested
    @DisplayName("Pull requests")
    class PullRequests {

        @Test
        @DisplayName("Should send every supplied search criterion")
        void testGetPullRequestsWithAllCriteria_SendsQueryParameters() throws InterruptedException {
            enqueueJson("""
                    {"value": [{"pullRequestId": 1, "isDraft": true}]}
                    """);
            PullRequestSearchCriteria criteria = PullRequestSearchCriteria.builder()
                    .creatorId("creator")
                    .reviewerId("reviewer")
                    .repositoryId(REPOSITORY)
                    .status("completed")
                    .targetRefName("refs/heads/main")
                    .sourceRefName("refs/heads/feature")
                    .sourceRepositoryId("source")
                    .queryTimeRangeType("closed")
                    .minTime(Instant.parse("2026-01-01T00:00:00Z"))
                    .top(10)
                    .skip(20)
                    .build();

            StepVerifier.create(client.getPullRequests(criteria))
                    .assertNext(prs -> {
                        assertThat(prs).extracting(AzurePullRequest::getPullRequestId).containsExactly(1);
                        assertThat(prs.getFirst().isDraft()).isTrue();
                    })
                    .verifyComplete();

            var url = takeRequest().getRequestUrl();
            assertThat(url.encodedPath()).isEqualTo("/my-project/_apis/git/pullrequests");
            assertThat(url.queryParameterNames()).hasSize(13);
            assertThat(url.queryParameter("searchCriteria.creatorId")).isEqualTo("creator");
            assertThat(url.queryParameter("searchCriteria.reviewerId")).isEqualTo("reviewer");
            assertThat(url.queryParameter("searchCriteria.repositoryId")).isEqualTo(REPOSITORY);
            assertThat(url.queryParameter("searchCriteria.status")).isEqualTo("completed");
            assertThat(url.queryParameter("searchCriteria.targetRefName")).isEqualTo("refs/heads/main");
            assertThat(url.queryParameter("searchCriteria.sourceRefName")).isEqualTo("refs/heads/feature");
            assertThat(url.queryParameter("searchCriteria.sourceRepositoryId")).isEqualTo("source");
            assertThat(url.queryParameter("searchCriteria.queryTimeRangeType")).isEqualTo("closed");
            assertThat(url.queryParameter("searchCriteria.minTime")).isEqualTo("2026-01-01T00:00:00Z");
            assertThat(url.queryParameter("$top")).isEqualTo("10");
            assertThat(url.queryParameter("$skip")).isEqualTo("20");
            assertThat(url.queryParameter("searchCriteria.includeLinks")).isEqualTo("true");
        }

        @Test
        @DisplayName("Should omit null criteria and return an empty list for no results")
        void testGetPullRequestsWithoutCriteria_OmitsParameters() throws InterruptedException {
            enqueueJson("{}");
            PullRequestSearchCriteria criteria = PullRequestSearchCriteria.builder()
                    .status(null)
                    .includeLinks(null)
                    .build();

            StepVerifier.create(client.getPullRequests(criteria))
                    .assertNext(prs -> assertThat(prs).isEmpty())
                    .verifyComplete();

            assertThat(takeRequest().getRequestUrl().queryParameterNames()).containsExactly("api-version");
        }

        @Test
        @DisplayName("Should fetch a single pull request")
        void testGetPullRequestById_ReturnsPullRequest() throws InterruptedException {
            enqueueJson("""
                    {"pullRequestId": 42, "title": "Fix"}
                    """);

            StepVerifier.create(client.getPullRequestById(42))
                    .assertNext(pr -> assertThat(pr.getTitle()).isEqualTo("Fix"))
                    .verifyComplete();

            assertRequest("GET", "/my-project/_apis/git/pullrequests/42?api-version=7.1");
        }
    }

    @Nested
    @DisplayName("Comments")
    class Comments {

        @Test
        @DisplayName("Should return comment threads")
        void testGetCommentThreads_ReturnsThreads() throws InterruptedException {
            enqueueJson("""
                    {"value": [{"id": 7}]}
                    """);

            StepVerifier.create(client.getCommentThreadsByPullRequestId(REPOSITORY, 42))
                    .assertNext(threads -> assertThat(threads).extracting(AzurePullRequestThread::getId)
                            .containsExactly(7))
                    .verifyComplete();

            assertRequest("GET", THREADS_PATH + "?api-version=7.1");
        }

        @Test
        @DisplayName("Should return an empty list when there are no threads")
        void testGetCommentThreadsWithoutValue_ReturnsEmptyList() {
            enqueueJson("{}");

            StepVerifier.create(client.getCommentThreadsByPullRequestId(REPOSITORY, 42))
                    .assertNext(threads -> assertThat(threads).isEmpty())
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should fetch one comment thread")
        void testGetCommentThreadById_ReturnsThread() throws InterruptedException {
            enqueueJson("""
                    {"id": 7}
                    """);

            StepVerifier.create(client.getCommentThreadById(REPOSITORY, 42, 7))
                    .assertNext(thread -> assertThat(thread.getId()).isEqualTo(7))
                    .verifyComplete();

            assertRequest("GET", THREAD_PATH + "?api-version=7.1");
        }

        @Test
        @DisplayName("Should fetch one comment")
        void testGetCommentById_ReturnsComment() throws InterruptedException {
            enqueueJson("""
                    {"id": 3}
                    """);

            StepVerifier.create(client.getCommentById(REPOSITORY, 42, 7, 3))
                    .assertNext(comment -> assertThat(comment.getId()).isEqualTo(3))
                    .verifyComplete();

            assertRequest("GET", THREAD_PATH + "/comments/3?api-version=7.1-preview.1");
        }

        @Test
        @DisplayName("Should create a new active thread")
        void testCreateCommentThread_PostsThread() throws InterruptedException {
            enqueueJson("""
                    {"id": 8}
                    """);

            StepVerifier.create(client.createCommentThreadOnPullRequest(REPOSITORY, 42, "Hello"))
                    .assertNext(thread -> assertThat(thread.getId()).isEqualTo(8))
                    .verifyComplete();

            RecordedRequest request = assertRequest("POST", THREADS_PATH + "?api-version=7.1");
            assertThat(request.getBody().readUtf8())
                    .contains("\"content\":\"Hello\"", "\"parentCommentId\":0", "\"status\":1");
        }

        @Test
        @DisplayName("Should post a reply to the parent comment")
        void testAddReply_PostsComment() throws InterruptedException {
            enqueueJson("{}");

            StepVerifier.create(client.addReplyToCommentThread(REPOSITORY, 42, 7, 1, "Reply"))
                    .verifyComplete();

            RecordedRequest request = assertRequest("POST", THREAD_PATH + "/comments?api-version=7.1");
            assertThat(request.getBody().readUtf8())
                    .contains("\"content\":\"Reply\"", "\"parentCommentId\":1", "\"commentType\":1");
        }

        @Test
        @DisplayName("Should update comment content")
        void testUpdateComment_PatchesContent() throws InterruptedException {
            enqueueJson("{}");

            StepVerifier.create(client.updateCommentInThread(REPOSITORY, 42, 7, 3, "Edited"))
                    .verifyComplete();

            RecordedRequest request = assertRequest("PATCH", THREAD_PATH + "/comments/3?api-version=7.1");
            assertThat(request.getBody().readUtf8()).isEqualTo("{\"content\":\"Edited\"}");
        }

        @Test
        @DisplayName("Should update the thread status")
        void testUpdateThreadStatus_PatchesStatus() throws InterruptedException {
            enqueueJson("{}");
            PullRequestCommentStatus status = PullRequestCommentStatus.RESOLVED;

            StepVerifier.create(client.updateCommentThreadStatus(REPOSITORY, 42, 7, status))
                    .verifyComplete();

            RecordedRequest request = assertRequest("PATCH", THREAD_PATH + "?api-version=7.1");
            assertThat(request.getBody().readUtf8())
                    .isEqualTo("{\"status\":" + status.getAzureStatus() + "}");
        }

        @Test
        @DisplayName("Should delete a comment")
        void testDeleteComment_SendsDelete() throws InterruptedException {
            enqueueJson("{}");

            StepVerifier.create(client.deleteCommentFromThread(REPOSITORY, 42, 7, 3)).verifyComplete();

            assertRequest("DELETE", THREAD_PATH + "/comments/3?api-version=7.1");
        }

        @Test
        @DisplayName("Should like a comment")
        void testAddLike_SendsPost() throws InterruptedException {
            enqueueJson("{}");

            StepVerifier.create(client.addLikeToComment(REPOSITORY, 42, 7, 3)).verifyComplete();

            assertRequest("POST", THREAD_PATH + "/comments/3/likes?api-version=7.1-preview.1");
        }

        @Test
        @DisplayName("Should remove a like")
        void testRemoveLike_SendsDelete() throws InterruptedException {
            enqueueJson("{}");

            StepVerifier.create(client.removeLikeFromComment(REPOSITORY, 42, 7, 3)).verifyComplete();

            assertRequest("DELETE", THREAD_PATH + "/comments/3/likes?api-version=7.1-preview.1");
        }
    }

    @Nested
    @DisplayName("Work items")
    class WorkItems {

        @Test
        @DisplayName("Should fetch linked IDs and then their details in one batch")
        void testGetWorkItems_ReturnsDetails() throws InterruptedException {
            enqueueJson("""
                    {"value": [{"id": "1"}, {"id": "2"}]}
                    """);
            enqueueJson("""
                    {"value": [
                      {"id": 1, "fields": {"System.Title": "Fix", "System.WorkItemType": "Bug",
                                           "System.State": "Active"}},
                      {"id": 2}
                    ]}
                    """);

            StepVerifier.create(client.getWorkItemsByPullRequestId(REPOSITORY, 42))
                    .assertNext(items -> assertThat(items).containsExactly(
                            new WorkItemDto(1, "Fix", "Bug", "Active",
                                    "https://dev.azure.com/my-org/my-project/_workitems/edit/1"),
                            new WorkItemDto(2, "Unknown", "Unknown", "Unknown",
                                    "https://dev.azure.com/my-org/my-project/_workitems/edit/2")))
                    .verifyComplete();

            assertThat(takeRequest().getRequestUrl().encodedPath())
                    .isEqualTo("/my-project/_apis/git/repositories/repo-guid/pullrequests/42/workitems");
            assertThat(takeRequest().getRequestUrl().queryParameter("ids")).isEqualTo("1,2");
        }

        @Test
        @DisplayName("Should skip the detail lookup when nothing is linked")
        void testGetWorkItemsWithoutLinks_ReturnsEmptyList() {
            enqueueJson("""
                    {"value": []}
                    """);

            StepVerifier.create(client.getWorkItemsByPullRequestId(REPOSITORY, 42))
                    .assertNext(items -> assertThat(items).isEmpty())
                    .verifyComplete();

            assertThat(server.getRequestCount()).isEqualTo(1);
        }

        @Test
        @DisplayName("Should return an empty list when the link lookup fails")
        void testGetWorkItemsLinkError_ReturnsEmptyList() {
            server.enqueue(new MockResponse().setResponseCode(500));

            StepVerifier.create(client.getWorkItemsByPullRequestId(REPOSITORY, 42))
                    .assertNext(items -> assertThat(items).isEmpty())
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should return an empty list when the detail lookup fails")
        void testGetWorkItemsDetailError_ReturnsEmptyList() {
            enqueueJson("""
                    {"value": [{"id": 1}]}
                    """);
            server.enqueue(new MockResponse().setResponseCode(500));

            StepVerifier.create(client.getWorkItemsByPullRequestId(REPOSITORY, 42))
                    .assertNext(items -> assertThat(items).isEmpty())
                    .verifyComplete();
        }
    }

    @Nested
    @DisplayName("Policy evaluations")
    class PolicyEvaluations {

        @Test
        @DisplayName("Should encode the artifact ID and map evaluations")
        void testGetPolicyEvaluations_ReturnsEvaluations() throws InterruptedException {
            enqueueJson("""
                    {"value": [{"status": "approved",
                                "configuration": {"isBlocking": true, "type": {"displayName": "Build"}}}]}
                    """);

            StepVerifier.create(client.getPolicyEvaluations("project-guid", 42))
                    .assertNext(evaluations -> {
                        assertThat(evaluations).hasSize(1);
                        assertThat(evaluations.getFirst().isBlocking()).isTrue();
                        assertThat(evaluations.getFirst().getStatus()).isEqualTo("approved");
                    })
                    .verifyComplete();

            RecordedRequest request = takeRequest();
            assertThat(request.getPath()).contains("artifactId=vstfs%3A%2F%2F%2F");
            assertThat(request.getRequestUrl().queryParameter("artifactId"))
                    .isEqualTo("vstfs:///CodeReview/CodeReviewId/project-guid/42");
        }

        @ParameterizedTest(name = "HTTP {0} returns an empty list")
        @ValueSource(ints = {200, 404, 500})
        void testGetPolicyEvaluationsWithoutData_ReturnsEmptyList(int responseCode) {
            server.enqueue(new MockResponse()
                    .setResponseCode(responseCode)
                    .addHeader("Content-Type", "application/json")
                    .setBody("{}"));

            StepVerifier.create(client.getPolicyEvaluations("project-guid", 42))
                    .assertNext(evaluations -> assertThat(evaluations).isEmpty())
                    .verifyComplete();
        }
    }

    static Stream<Named<Function<AzureDevOpsClient, Mono<?>>>> propagatingCalls() {
        return Stream.of(
                call("getCurrentUser", AzureDevOpsClient::getCurrentUser),
                call("getProjectId", AzureDevOpsClient::getProjectId),
                call("searchAzureIdentities", c -> c.searchAzureIdentities("a")),
                call("getMyRecentIdentities", AzureDevOpsClient::getMyRecentIdentities),
                call("getPullRequests", c -> c.getPullRequests(PullRequestSearchCriteria.builder().build())),
                call("getPullRequestById", c -> c.getPullRequestById(42)),
                call("getCommentThreads", c -> c.getCommentThreadsByPullRequestId(REPOSITORY, 42)),
                call("addReply", c -> c.addReplyToCommentThread(REPOSITORY, 42, 7, 1, "x")),
                call("deleteComment", c -> c.deleteCommentFromThread(REPOSITORY, 42, 7, 3)),
                call("addLike", c -> c.addLikeToComment(REPOSITORY, 42, 7, 3)));
    }

    @ParameterizedTest
    @MethodSource("propagatingCalls")
    @DisplayName("Should propagate HTTP errors")
    void testHttpError_PropagatesException(Function<AzureDevOpsClient, Mono<?>> call) {
        server.enqueue(new MockResponse().setResponseCode(500));

        StepVerifier.create(call.apply(client))
                .verifyError(WebClientResponseException.InternalServerError.class);
    }

    private static Named<Function<AzureDevOpsClient, Mono<?>>> call(
            String name, Function<AzureDevOpsClient, Mono<?>> call) {
        return Named.of(name, call);
    }

    private void enqueueJson(String body) {
        server.enqueue(new MockResponse()
                .addHeader("Content-Type", "application/json")
                .setBody(body));
    }

    private RecordedRequest takeRequest() throws InterruptedException {
        RecordedRequest request = server.takeRequest(5, TimeUnit.SECONDS);
        assertThat(request).isNotNull();
        return request;
    }

    private RecordedRequest assertRequest(String method, String path) throws InterruptedException {
        RecordedRequest request = takeRequest();
        assertThat(request.getMethod()).isEqualTo(method);
        assertThat(request.getPath()).isEqualTo(path);
        return request;
    }
}
