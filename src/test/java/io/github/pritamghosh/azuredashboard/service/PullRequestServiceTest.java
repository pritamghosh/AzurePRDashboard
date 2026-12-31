package io.github.pritamghosh.azuredashboard.service;

import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient;
import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient.PolicyEvaluation;
import io.github.pritamghosh.azuredashboard.client.PullRequestSearchCriteria;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequest;
import io.github.pritamghosh.azuredashboard.config.AzureDevOpsProperties;
import io.github.pritamghosh.azuredashboard.config.RepositoryGroupConfig;
import io.github.pritamghosh.azuredashboard.context.CurrentUserContext;
import io.github.pritamghosh.azuredashboard.model.DashboardSummaryRequest;
import io.github.pritamghosh.azuredashboard.model.PolicyEvaluationDto;
import io.github.pritamghosh.azuredashboard.model.PullRequestDto;
import io.github.pritamghosh.azuredashboard.model.PullRequestQuery;
import io.github.pritamghosh.azuredashboard.model.RepositoryCountDto;
import io.github.pritamghosh.azuredashboard.model.RepositoryGroupDto;
import io.github.pritamghosh.azuredashboard.model.ReviewerDto;

import java.time.Instant;
import java.time.Period;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("PullRequestService Tests")
class PullRequestServiceTest {

    private static final String USER_ID = "user-guid";
    private static final String PROJECT_ID = "project-guid";
    private static final int PULL_REQUEST_ID = 42;

    @Mock
    private AzureDevOpsClient client;

    @Mock
    private CurrentUserContext userContext;

    private PullRequestService service;

    @BeforeEach
    void setUp() {
        AzureDevOpsProperties props = new AzureDevOpsProperties();
        props.setOrganization("MyOrg");
        props.getPr().getMy().setCompleted(
                new AzureDevOpsProperties.CompletedPullRequestProperties(Period.ofMonths(6)));
        props.setRepositoryGroups(List.of(
                group("Backend", "api-", "svc-"),
                group("Frontend", "web-"),
                group("Empty", "none-")));
        service = new PullRequestService(client, props, userContext);
    }

    @Nested
    @DisplayName("refreshPullRequest")
    class RefreshPullRequest {

        @BeforeEach
        void setUpUser() {
            when(userContext.getUserId()).thenReturn(Mono.just(USER_ID));
        }

        @Test
        @DisplayName("Should map every field of the refreshed pull request")
        void testRefreshPullRequest_ReturnsMappedDto() {
            AzurePullRequest pr = pullRequest(PULL_REQUEST_ID, "API-orders");
            pr.setCreatedBy(identity("Jane"));
            pr.setClosedDate("2026-01-02T00:00:00Z");
            pr.setReviewers(List.of(reviewer(USER_ID, "Me", true, 10)));
            when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.just(pr));

            StepVerifier.create(service.refreshPullRequest(PULL_REQUEST_ID))
                    .assertNext(dto -> {
                        assertThat(dto.id()).isEqualTo(PULL_REQUEST_ID);
                        assertThat(dto.title()).isEqualTo("Title 42");
                        assertThat(dto.repositoryName()).isEqualTo("API-orders");
                        assertThat(dto.repositoryId()).isEqualTo("repo-guid");
                        assertThat(dto.targetBranch()).isEqualTo("main");
                        assertThat(dto.status()).isEqualTo("active");
                        assertThat(dto.createdDate()).isEqualTo("2026-01-01T00:00:00Z");
                        assertThat(dto.completedDate()).isEqualTo("2026-01-02T00:00:00Z");
                        assertThat(dto.author()).isEqualTo("Jane");
                        assertThat(dto.url()).isEqualTo(
                                "https://myorg.visualstudio.com/Project/_git/API-orders/pullrequest/42");
                        assertThat(dto.reviewerType()).isEqualTo("Required");
                        assertThat(dto.group()).isEqualTo("Backend");
                        assertThat(dto.mergeInfo().myVote()).isEqualTo("Approved");
                        assertThat(dto.mergeInfo().readyToMerge()).isTrue();
                    })
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should apply defaults when optional values are missing")
        void testRefreshPullRequestWithMissingValues_AppliesDefaults() {
            AzurePullRequest pr = pullRequest(PULL_REQUEST_ID, "tools");
            pr.setTargetRefName(null);
            pr.setMergeStatus(null);
            when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.just(pr));

            StepVerifier.create(service.refreshPullRequest(PULL_REQUEST_ID))
                    .assertNext(dto -> {
                        assertThat(dto.author()).isEqualTo(PullRequestService.UNKNOWN);
                        assertThat(dto.targetBranch()).isNull();
                        assertThat(dto.group()).isEqualTo("Other");
                        assertThat(dto.reviewerType()).isNull();
                        assertThat(dto.mergeInfo().mergeStatus()).isEqualTo("notSet");
                        assertThat(dto.mergeInfo().readyToMerge()).isFalse();
                        assertThat(dto.mergeInfo().myVote()).isNull();
                        assertThat(dto.mergeInfo().reviewers()).isEmpty();
                    })
                    .verifyComplete();
        }

        @ParameterizedTest(name = "vote {0} maps to {1}")
        @CsvSource({
            "10, Approved",
            "5, ApprovedWithSuggestions",
            "0, NoVote",
            "-5, WaitingForAuthor",
            "-10, Rejected"
        })
        void testRefreshPullRequest_MapsVote(int vote, String expected) {
            AzurePullRequest pr = pullRequest(PULL_REQUEST_ID, "tools");
            pr.setReviewers(List.of(reviewer(USER_ID, "Me", false, vote)));
            when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.just(pr));

            StepVerifier.create(service.refreshPullRequest(PULL_REQUEST_ID))
                    .assertNext(dto -> {
                        assertThat(dto.mergeInfo().myVote()).isEqualTo(expected);
                        assertThat(dto.reviewerType()).isEqualTo("Optional");
                    })
                    .verifyComplete();
        }

        @ParameterizedTest(name = "status={0}, draft={1}, requiredVote={2} -> ready={3}")
        @CsvSource({
            "succeeded, false, 10, true",
            "conflicts, false, 10, false",
            "succeeded, true, 10, false",
            "succeeded, false, 5, false"
        })
        void testRefreshPullRequest_ResolvesMergeReadiness(
                String mergeStatus, boolean draft, int requiredVote, boolean expected) {
            AzurePullRequest pr = pullRequest(PULL_REQUEST_ID, "tools");
            pr.setMergeStatus(mergeStatus);
            pr.setDraft(draft);
            pr.setReviewers(List.of(reviewer("other", "Other", true, requiredVote)));
            when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.just(pr));

            StepVerifier.create(service.refreshPullRequest(PULL_REQUEST_ID))
                    .assertNext(dto -> assertThat(dto.mergeInfo().readyToMerge()).isEqualTo(expected))
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should order required reviewers first and then by display name")
        void testRefreshPullRequest_SortsReviewers() {
            AzurePullRequest pr = pullRequest(PULL_REQUEST_ID, "tools");
            pr.setReviewers(List.of(
                    reviewer("1", "adam", false, 0),
                    reviewer("2", "Zoe", true, 0),
                    reviewer("3", "bob", true, 0)));
            when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.just(pr));

            StepVerifier.create(service.refreshPullRequest(PULL_REQUEST_ID))
                    .assertNext(dto -> assertThat(dto.mergeInfo().reviewers())
                            .extracting(ReviewerDto::displayName)
                            .containsExactly("bob", "Zoe", "adam"))
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should map auto-complete settings")
        void testRefreshPullRequestWithAutoComplete_MapsOptions() {
            AzurePullRequest pr = pullRequest(PULL_REQUEST_ID, "tools");
            pr.setAutoCompleteSetBy(identity("Jane"));
            AzurePullRequest.CompletionOptions options = new AzurePullRequest.CompletionOptions();
            options.setMergeStrategy("squash");
            options.setDeleteSourceBranch(true);
            options.setTransitionWorkItems(true);
            pr.setCompletionOptions(options);
            when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.just(pr));

            StepVerifier.create(service.refreshPullRequest(PULL_REQUEST_ID))
                    .assertNext(dto -> {
                        PullRequestDto.MergeInfo mergeInfo = dto.mergeInfo();
                        assertThat(mergeInfo.autoCompleteSetBy()).isEqualTo("Jane");
                        assertThat(mergeInfo.autoCompleteMergeStrategy()).isEqualTo("squash");
                        assertThat(mergeInfo.autoCompleteDeleteSourceBranch()).isTrue();
                        assertThat(mergeInfo.autoCompleteTransitionWorkItems()).isTrue();
                    })
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should complete empty when the pull request is not found")
        void testRefreshPullRequestNotFound_CompletesEmpty() {
            when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.empty());

            StepVerifier.create(service.refreshPullRequest(PULL_REQUEST_ID)).verifyComplete();
        }

        @Test
        @DisplayName("Should propagate client errors")
        void testRefreshPullRequestClientError_PropagatesError() {
            when(client.getPullRequestById(PULL_REQUEST_ID))
                    .thenReturn(Mono.error(new IllegalStateException("boom")));

            StepVerifier.create(service.refreshPullRequest(PULL_REQUEST_ID))
                    .verifyError(IllegalStateException.class);
        }
    }

    @Nested
    @DisplayName("getPolicyEvaluations")
    class GetPolicyEvaluations {

        @BeforeEach
        void setUpProject() {
            when(userContext.getProjectId()).thenReturn(Mono.just(PROJECT_ID));
        }

        @Test
        @DisplayName("Should filter notApplicable policies and resolve policy names")
        void testGetPolicyEvaluations_FiltersAndMaps() {
            PolicyEvaluation direct = evaluation("approved", "Build", "Ignored", true);
            PolicyEvaluation fallback = evaluation("rejected", null, "Reviewers", false);
            PolicyEvaluation unknown = evaluation("queued", null, null, false);
            PolicyEvaluation noConfiguration = new PolicyEvaluation();
            noConfiguration.setStatus("running");
            PolicyEvaluation notApplicable = evaluation("NOTAPPLICABLE", "Hidden", null, true);
            when(client.getPolicyEvaluations(PROJECT_ID, PULL_REQUEST_ID)).thenReturn(
                    Mono.just(List.of(direct, fallback, unknown, noConfiguration, notApplicable)));

            StepVerifier.create(service.getPolicyEvaluations(PULL_REQUEST_ID))
                    .assertNext(result -> assertThat(result)
                            .extracting(PolicyEvaluationDto::policyName, PolicyEvaluationDto::status,
                                    PolicyEvaluationDto::blocking)
                            .containsExactly(
                                    tuple("Build", "approved", true),
                                    tuple("Reviewers", "rejected", false),
                                    tuple("Unknown policy", "queued", false),
                                    tuple("Unknown policy", "running", false)))
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should propagate client errors")
        void testGetPolicyEvaluationsClientError_PropagatesError() {
            when(client.getPolicyEvaluations(PROJECT_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.error(new IllegalStateException("boom")));

            StepVerifier.create(service.getPolicyEvaluations(PULL_REQUEST_ID))
                    .verifyError(IllegalStateException.class);
        }
    }

    @Nested
    @DisplayName("Pull request lists")
    class PullRequestLists {

        @BeforeEach
        void setUpUser() {
            when(userContext.getUserId()).thenReturn(Mono.just(USER_ID));
        }

        @Test
        @DisplayName("Should search active pull requests by creator")
        void testGetMyPullRequests_SearchesByCreator() {
            when(client.getPullRequests(any())).thenReturn(Mono.just(List.of(pullRequest(1, "tools"))));

            StepVerifier.create(service.getMyPullRequests())
                    .assertNext(result -> assertThat(result).extracting(PullRequestDto::id).containsExactly(1))
                    .verifyComplete();

            PullRequestSearchCriteria criteria = capturedCriteria(1).getFirst();
            assertThat(criteria.getCreatorId()).isEqualTo(USER_ID);
            assertThat(criteria.getReviewerId()).isNull();
            assertThat(criteria.getStatus()).isEqualTo(PullRequestService.ACTIVE);
        }

        @Test
        @DisplayName("Should search active pull requests by reviewer")
        void testGetReviewPullRequests_SearchesByReviewer() {
            when(client.getPullRequests(any())).thenReturn(Mono.just(List.of(pullRequest(2, "tools"))));

            StepVerifier.create(service.getReviewPullRequests())
                    .assertNext(result -> assertThat(result).extracting(PullRequestDto::id).containsExactly(2))
                    .verifyComplete();

            PullRequestSearchCriteria criteria = capturedCriteria(1).getFirst();
            assertThat(criteria.getReviewerId()).isEqualTo(USER_ID);
            assertThat(criteria.getCreatorId()).isNull();
        }
    }

    @Nested
    @DisplayName("getMyCompletedPullRequests")
    class GetMyCompletedPullRequests {

        private final Instant cutoff = Instant.parse("2026-01-01T00:00:00Z");

        @BeforeEach
        void setUpUser() {
            when(userContext.getUserId()).thenReturn(Mono.just(USER_ID));
        }

        @Test
        @DisplayName("Should drop old or open pull requests and sort newest first")
        void testGetMyCompletedPullRequests_FiltersAndSorts() {
            when(client.getPullRequests(any())).thenReturn(Mono.just(List.of(
                    completed(1, "2026-01-01T00:00:00Z"),
                    completed(2, "2025-12-31T23:59:59Z"),
                    completed(3, "2026-03-01T00:00:00Z"),
                    completed(4, null))));

            StepVerifier.create(service.getMyCompletedPullRequests(new PullRequestQuery(cutoff, 1, 10)))
                    .assertNext(page -> {
                        assertThat(page.items()).extracting(PullRequestDto::id).containsExactly(3, 1);
                        assertThat(page.hasNext()).isFalse();
                    })
                    .verifyComplete();
        }

        @ParameterizedTest(name = "next page size {0} -> hasNext={1}")
        @CsvSource({"1, true", "0, false"})
        void testGetMyCompletedPullRequestsFullPage_ProbesNextPage(int nextSize, boolean hasNext) {
            List<AzurePullRequest> fullPage = List.of(
                    completed(1, "2026-02-01T00:00:00Z"),
                    completed(2, "2026-02-02T00:00:00Z"));
            List<AzurePullRequest> nextPage = IntStream.range(0, nextSize)
                    .mapToObj(i -> completed(3, "2026-02-03T00:00:00Z"))
                    .toList();
            when(client.getPullRequests(any()))
                    .thenReturn(Mono.just(fullPage))
                    .thenReturn(Mono.just(nextPage));

            StepVerifier.create(service.getMyCompletedPullRequests(new PullRequestQuery(cutoff, 2, 2)))
                    .assertNext(page -> {
                        assertThat(page.page()).isEqualTo(2);
                        assertThat(page.pageSize()).isEqualTo(2);
                        assertThat(page.hasNext()).isEqualTo(hasNext);
                    })
                    .verifyComplete();

            assertThat(capturedCriteria(2))
                    .extracting(PullRequestSearchCriteria::getSkip, PullRequestSearchCriteria::getTop,
                            PullRequestSearchCriteria::getMinTime)
                    .containsExactly(tuple(2, 2, cutoff), tuple(4, 1, cutoff));
        }
    }

    @Nested
    @DisplayName("getSummary")
    class GetSummary {

        @BeforeEach
        void setUpUser() {
            when(userContext.getUserId()).thenReturn(Mono.just(USER_ID));
        }

        @Test
        @DisplayName("Should return zero counts without querying when nothing is requested")
        void testGetSummaryNothingRequested_ReturnsZeroes() {
            StepVerifier.create(service.getSummary(new DashboardSummaryRequest(false, false, false)))
                    .assertNext(summary -> {
                        assertThat(summary.myActiveCount()).isZero();
                        assertThat(summary.reviewCount()).isZero();
                        assertThat(summary.myCompletedCount()).isZero();
                    })
                    .verifyComplete();

            verifyNoInteractions(client);
        }

        @Test
        @DisplayName("Should count each requested category")
        void testGetSummaryAllRequested_ReturnsCounts() {
            when(client.getPullRequests(any())).thenAnswer(invocation -> {
                PullRequestSearchCriteria criteria = invocation.getArgument(0);
                int size = criteria.getReviewerId() != null ? 2 : 1;
                size = "completed".equals(criteria.getStatus()) ? 3 : size;
                return Mono.just(Collections.nCopies(size, new AzurePullRequest()));
            });
            ZoneId zone = ZoneId.systemDefault();
            Instant earliest = Instant.now().atZone(zone).minusMonths(6).toInstant();

            StepVerifier.create(service.getSummary(new DashboardSummaryRequest(true, true, true)))
                    .assertNext(summary -> {
                        assertThat(summary.myActiveCount()).isEqualTo(1);
                        assertThat(summary.reviewCount()).isEqualTo(2);
                        assertThat(summary.myCompletedCount()).isEqualTo(3);
                        assertThat(summary.completedSince())
                                .isBetween(earliest, Instant.now().atZone(zone).minusMonths(6).toInstant());
                        assertThat(summary.lastRefreshed()).isBeforeOrEqualTo(Instant.now());
                    })
                    .verifyComplete();
        }
    }

    @Nested
    @DisplayName("getRepositoryGroupSummary")
    class GetRepositoryGroupSummary {

        @BeforeEach
        void setUpUser() {
            when(userContext.getUserId()).thenReturn(Mono.just(USER_ID));
        }

        @Test
        @DisplayName("Should aggregate by prefix, skip empty groups and collect unmatched repositories")
        void testGetRepositoryGroupSummary_GroupsRepositories() {
            stubLists(
                    List.of(pullRequest(1, "svc-b"), pullRequest(2, "API-a"), pullRequest(3, "tools")),
                    List.of(pullRequest(4, "svc-b"), pullRequest(5, "web-ui")));

            StepVerifier.create(service.getRepositoryGroupSummary())
                    .assertNext(summary -> {
                        assertThat(summary.getGroups())
                                .extracting(RepositoryGroupDto::getGroupName, RepositoryGroupDto::getMyCount,
                                        RepositoryGroupDto::getReviewCount, RepositoryGroupDto::getTotalCount)
                                .containsExactly(tuple("Backend", 2, 1, 3), tuple("Frontend", 0, 1, 1));
                        assertThat(summary.getGroups().getFirst().getRepositories())
                                .extracting(RepositoryCountDto::getRepositoryName)
                                .containsExactly("API-a", "svc-b");
                        assertThat(summary.getUngrouped().getGroupName()).isEqualTo("Other");
                        assertThat(summary.getUngrouped().getTotalCount()).isEqualTo(1);
                    })
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should return no groups when there are no pull requests")
        void testGetRepositoryGroupSummaryWithoutPullRequests_ReturnsEmptySummary() {
            stubLists(List.of(), List.of());

            StepVerifier.create(service.getRepositoryGroupSummary())
                    .assertNext(summary -> {
                        assertThat(summary.getGroups()).isEmpty();
                        assertThat(summary.getUngrouped()).isNull();
                    })
                    .verifyComplete();
        }

        private void stubLists(List<AzurePullRequest> mine, List<AzurePullRequest> review) {
            when(client.getPullRequests(any())).thenAnswer(invocation -> {
                PullRequestSearchCriteria criteria = invocation.getArgument(0);
                return Mono.just(criteria.getCreatorId() != null ? mine : review);
            });
        }
    }

    private List<PullRequestSearchCriteria> capturedCriteria(int calls) {
        ArgumentCaptor<PullRequestSearchCriteria> captor = ArgumentCaptor.forClass(PullRequestSearchCriteria.class);
        verify(client, times(calls)).getPullRequests(captor.capture());
        return captor.getAllValues();
    }

    private static RepositoryGroupConfig group(String name, String... prefixes) {
        RepositoryGroupConfig config = new RepositoryGroupConfig();
        config.setName(name);
        config.setPrefixes(Arrays.asList(prefixes));
        return config;
    }

    private static AzurePullRequest pullRequest(int id, String repositoryName) {
        AzurePullRequest.Repository repository = new AzurePullRequest.Repository();
        repository.setId("repo-guid");
        repository.setName(repositoryName);
        repository.setProject(new AzurePullRequest.ProjectDetails(PROJECT_ID, "Project"));

        AzurePullRequest pr = new AzurePullRequest();
        pr.setPullRequestId(id);
        pr.setTitle("Title " + id);
        pr.setStatus(PullRequestService.ACTIVE);
        pr.setTargetRefName("refs/heads/main");
        pr.setCreationDate("2026-01-01T00:00:00Z");
        pr.setMergeStatus("succeeded");
        pr.setRepository(repository);
        return pr;
    }

    private static AzurePullRequest completed(int id, String closedDate) {
        AzurePullRequest pr = pullRequest(id, "tools");
        pr.setClosedDate(closedDate);
        return pr;
    }

    private static AzurePullRequest.Identity identity(String displayName) {
        AzurePullRequest.Identity identity = new AzurePullRequest.Identity();
        identity.setDisplayName(displayName);
        return identity;
    }

    private static AzurePullRequest.Reviewer reviewer(String id, String name, boolean required, int vote) {
        AzurePullRequest.Reviewer reviewer = new AzurePullRequest.Reviewer();
        reviewer.setId(id);
        reviewer.setDisplayName(name);
        reviewer.setRequired(required);
        reviewer.setVote(vote);
        return reviewer;
    }

    private static PolicyEvaluation evaluation(
            String status, String typeName, String configurationTypeName, boolean blocking) {
        PolicyEvaluation.Configuration configuration = new PolicyEvaluation.Configuration();
        configuration.setBlocking(blocking);
        configuration.setType(policyType(configurationTypeName));

        PolicyEvaluation evaluation = new PolicyEvaluation();
        evaluation.setStatus(status);
        evaluation.setPolicyType(policyType(typeName));
        evaluation.setConfiguration(configuration);
        return evaluation;
    }

    private static PolicyEvaluation.PolicyType policyType(String displayName) {
        PolicyEvaluation.PolicyType type = new PolicyEvaluation.PolicyType();
        type.setDisplayName(displayName);
        return type;
    }
}
