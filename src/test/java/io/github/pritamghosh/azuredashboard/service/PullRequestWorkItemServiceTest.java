package io.github.pritamghosh.azuredashboard.service;

import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequest;
import io.github.pritamghosh.azuredashboard.model.WorkItemDto;

import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("PullRequestWorkItemService Tests")
class PullRequestWorkItemServiceTest {

    private static final int PULL_REQUEST_ID = 42;
    private static final String REPOSITORY_ID = "repo-guid";

    @Mock
    private AzureDevOpsClient client;

    @InjectMocks
    private PullRequestWorkItemService pullRequestWorkItemService;

    @Test
    @DisplayName("Should return linked work items when the pull request has a repository ID")
    void testGetWorkItemsByPullRequestIdWithRepository_ReturnsWorkItems() {
        List<WorkItemDto> workItems = List.of(
                new WorkItemDto(1, "Fix login", "Bug", "Active", "https://example/1"),
                new WorkItemDto(2, "Add dashboard", "User Story", "New", "https://example/2"));
        when(client.getPullRequestById(PULL_REQUEST_ID))
                .thenReturn(Mono.just(pullRequestWithRepository(repository(REPOSITORY_ID))));
        when(client.getWorkItemsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                .thenReturn(Mono.just(workItems));

        StepVerifier.create(pullRequestWorkItemService.getWorkItemsByPullRequestId(PULL_REQUEST_ID))
                .assertNext(result -> assertThat(result).containsExactlyElementsOf(workItems))
                .verifyComplete();

        verify(client).getWorkItemsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("pullRequestsWithoutRepositoryId")
    @DisplayName("Should return an empty list without calling work items API when repository ID is missing")
    void testGetWorkItemsByPullRequestIdWithoutRepositoryId_ReturnsEmptyList(
            String scenario,
            AzurePullRequest pullRequest) {
        when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.just(pullRequest));

        StepVerifier.create(pullRequestWorkItemService.getWorkItemsByPullRequestId(PULL_REQUEST_ID))
                .assertNext(result -> assertThat(result).isEmpty())
                .verifyComplete();

        verify(client, never()).getWorkItemsByPullRequestId(anyString(), anyInt());
    }

    @Test
    @DisplayName("Should return an empty list when fetching the pull request fails")
    void testGetPullRequestByIdError_ReturnsEmptyList() {
        when(client.getPullRequestById(PULL_REQUEST_ID))
                .thenReturn(Mono.error(new IllegalStateException("Azure unavailable")));

        StepVerifier.create(pullRequestWorkItemService.getWorkItemsByPullRequestId(PULL_REQUEST_ID))
                .assertNext(result -> assertThat(result).isEmpty())
                .verifyComplete();

        verify(client, never()).getWorkItemsByPullRequestId(anyString(), anyInt());
    }

    @Test
    @DisplayName("Should return an empty list when fetching work items fails")
    void testGetWorkItemsByPullRequestIdClientError_ReturnsEmptyList() {
        when(client.getPullRequestById(PULL_REQUEST_ID))
                .thenReturn(Mono.just(pullRequestWithRepository(repository(REPOSITORY_ID))));
        when(client.getWorkItemsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                .thenReturn(Mono.error(new IllegalStateException("Work items API failed")));

        StepVerifier.create(pullRequestWorkItemService.getWorkItemsByPullRequestId(PULL_REQUEST_ID))
                .assertNext(result -> assertThat(result).isEmpty())
                .verifyComplete();
    }

    @Test
    @DisplayName("Should complete empty when the pull request is not returned")
    void testGetPullRequestByIdEmpty_CompletesEmpty() {
        when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.empty());

        StepVerifier.create(pullRequestWorkItemService.getWorkItemsByPullRequestId(PULL_REQUEST_ID))
                .verifyComplete();

        verify(client, never()).getWorkItemsByPullRequestId(anyString(), anyInt());
    }

    private static Stream<Arguments> pullRequestsWithoutRepositoryId() {
        return Stream.of(
                Arguments.of("repository is null", pullRequestWithRepository(null)),
                Arguments.of("repository ID is null", pullRequestWithRepository(repository(null))));
    }

    private static AzurePullRequest pullRequestWithRepository(AzurePullRequest.Repository repository) {
        AzurePullRequest pullRequest = new AzurePullRequest();
        pullRequest.setPullRequestId(PULL_REQUEST_ID);
        pullRequest.setRepository(repository);
        return pullRequest;
    }

    private static AzurePullRequest.Repository repository(String id) {
        AzurePullRequest.Repository repository = new AzurePullRequest.Repository();
        repository.setId(id);
        return repository;
    }
}
