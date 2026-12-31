/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.controller;

import io.github.pritamghosh.azuredashboard.config.AzureDevOpsProperties;
import io.github.pritamghosh.azuredashboard.context.CurrentUserContext;
import io.github.pritamghosh.azuredashboard.model.DashboardSummaryDto;
import io.github.pritamghosh.azuredashboard.model.DashboardSummaryRequest;
import io.github.pritamghosh.azuredashboard.model.PolicyEvaluationDto;
import io.github.pritamghosh.azuredashboard.model.PullRequestDto;
import io.github.pritamghosh.azuredashboard.model.PullRequestPage;
import io.github.pritamghosh.azuredashboard.model.PullRequestQuery;
import io.github.pritamghosh.azuredashboard.model.RepositoryCountDto;
import io.github.pritamghosh.azuredashboard.model.RepositoryGroupDto;
import io.github.pritamghosh.azuredashboard.model.RepositoryGroupSummaryDto;
import io.github.pritamghosh.azuredashboard.model.UserDto;
import io.github.pritamghosh.azuredashboard.service.PullRequestService;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PullRequestController.class)
@EnableConfigurationProperties(AzureDevOpsProperties.class)
@TestPropertySource(properties = {
        "azure.devops.pr.my.completed.default-timeframe=P6M",
        "azure.devops.pr.my.completed.default-page=1",
        "azure.devops.pr.my.completed.default-page-size=10"
})
@DisplayName("PullRequestController Tests")
class PullRequestControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PullRequestService pullRequestService;

    @MockitoBean
    private CurrentUserContext userContext;

    private static PullRequestDto pullRequest(int id) {
        return PullRequestDto.builder()
                .id(id)
                .title("Add feature")
                .repositoryName("repo")
                .build();
    }

    private MvcResult startAsync(MockHttpServletRequestBuilder builder) throws Exception {
        return mockMvc.perform(builder)
                .andExpect(request().asyncStarted())
                .andReturn();
    }

    @Nested
    @DisplayName("GET /api/user")
    class GetCurrentUser {

        @Test
        @DisplayName("Should return the current user")
        void testGetCurrentUser_ReturnsUser() throws Exception {
            when(userContext.getUserInfo())
                    .thenReturn(Mono.just(new UserDto("alice-id", "Alice", "https://img/alice")));

            MvcResult result = startAsync(get("/api/user"));

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value("alice-id"))
                    .andExpect(jsonPath("$.displayName").value("Alice"))
                    .andExpect(jsonPath("$.imageUrl").value("https://img/alice"));
        }
    }

    @Nested
    @DisplayName("GET pull request lists and details")
    class GetPullRequests {

        @Test
        @DisplayName("Should return the current user's pull requests")
        void testGetMyPullRequests_ReturnsList() throws Exception {
            when(pullRequestService.getMyPullRequests()).thenReturn(Mono.just(List.of(pullRequest(1))));

            MvcResult result = startAsync(get("/api/pullrequests/mine"));

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].id").value(1))
                    .andExpect(jsonPath("$[0].title").value("Add feature"))
                    .andExpect(jsonPath("$[0].mergeInfo.mergeStatus").value("notSet"));
        }

        @Test
        @DisplayName("Should return pull requests awaiting review")
        void testGetReviewPullRequests_ReturnsList() throws Exception {
            when(pullRequestService.getReviewPullRequests()).thenReturn(Mono.just(List.of(pullRequest(2))));

            MvcResult result = startAsync(get("/api/pullrequests/review"));

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].id").value(2));
        }

        @Test
        @DisplayName("Should return the refreshed pull request")
        void testRefreshPullRequest_ReturnsPullRequest() throws Exception {
            when(pullRequestService.refreshPullRequest(42)).thenReturn(Mono.just(pullRequest(42)));

            MvcResult result = startAsync(get("/api/pullrequests/42"));

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(42));

            verify(pullRequestService).refreshPullRequest(42);
        }

        @Test
        @DisplayName("Should propagate the service error status")
        void testRefreshUnknownPullRequest_ReturnsNotFound() throws Exception {
            when(pullRequestService.refreshPullRequest(99))
                    .thenReturn(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND)));

            MvcResult result = startAsync(get("/api/pullrequests/99"));

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("Should return policy evaluations")
        void testGetPolicyEvaluations_ReturnsPolicies() throws Exception {
            when(pullRequestService.getPolicyEvaluations(42))
                    .thenReturn(Mono.just(List.of(new PolicyEvaluationDto("Build", "approved", true))));

            MvcResult result = startAsync(get("/api/pullrequests/42/policy-evaluations"));

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].policyName").value("Build"))
                    .andExpect(jsonPath("$[0].status").value("approved"))
                    .andExpect(jsonPath("$[0].blocking").value(true));
        }

        @ParameterizedTest
        @ValueSource(strings = {"/api/pullrequests/abc", "/api/pullrequests/abc/policy-evaluations"})
        @DisplayName("Should reject a non-numeric pull request ID")
        void testNonNumericPullRequestId_ReturnsBadRequest(String url) throws Exception {
            mockMvc.perform(get(url))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(pullRequestService);
        }
    }

    @Nested
    @DisplayName("GET /api/pullrequests/mine/completed")
    class GetMyCompletedPullRequests {

        private final ArgumentCaptor<PullRequestQuery> query = ArgumentCaptor.forClass(PullRequestQuery.class);

        @Test
        @DisplayName("Should apply the configured timeframe and pagination defaults")
        void testGetCompletedWithoutParameters_UsesDefaults() throws Exception {
            when(pullRequestService.getMyCompletedPullRequests(any()))
                    .thenReturn(Mono.just(new PullRequestPage(List.of(pullRequest(7)), 1, 10, true)));
            Instant before = sixMonthsBefore(Instant.now());

            MvcResult result = startAsync(get("/api/pullrequests/mine/completed"));

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].id").value(7))
                    .andExpect(jsonPath("$.page").value(1))
                    .andExpect(jsonPath("$.pageSize").value(10))
                    .andExpect(jsonPath("$.hasNext").value(true));

            verify(pullRequestService).getMyCompletedPullRequests(query.capture());
            assertThat(query.getValue().page()).isEqualTo(1);
            assertThat(query.getValue().pageSize()).isEqualTo(10);
            assertThat(query.getValue().completedSince())
                    .isBetween(before, sixMonthsBefore(Instant.now()));
        }

        @Test
        @DisplayName("Should use the requested timeframe and pagination")
        void testGetCompletedWithParameters_UsesRequestedValues() throws Exception {
            when(pullRequestService.getMyCompletedPullRequests(any()))
                    .thenReturn(Mono.just(new PullRequestPage(List.of(), 3, 100, false)));
            Instant before = Instant.now().minus(Duration.ofDays(30));

            MvcResult result = startAsync(get("/api/pullrequests/mine/completed")
                    .param("timeframe", "30d")
                    .param("page", "3")
                    .param("pageSize", "100"));

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk());

            verify(pullRequestService).getMyCompletedPullRequests(query.capture());
            assertThat(query.getValue().page()).isEqualTo(3);
            assertThat(query.getValue().pageSize()).isEqualTo(100);
            assertThat(query.getValue().completedSince())
                    .isBetween(before, Instant.now().minus(Duration.ofDays(30)));
        }

        @ParameterizedTest
        @CsvSource({
                "timeframe, 0d",
                "timeframe, -1d",
                "timeframe, abc",
                "page, 0",
                "page, abc",
                "pageSize, 0",
                "pageSize, 101"
        })
        @DisplayName("Should reject invalid parameters")
        void testGetCompletedWithInvalidParameter_ReturnsBadRequest(String name, String value) throws Exception {
            mockMvc.perform(get("/api/pullrequests/mine/completed").param(name, value))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(pullRequestService);
        }

        @ParameterizedTest
        @MethodSource("io.github.pritamghosh.azuredashboard.controller.PullRequestControllerTest#rangeErrors")
        @DisplayName("Should map a range error thrown by the service to 400")
        void testGetCompletedWithThrownRangeError_ReturnsBadRequest(RuntimeException error) throws Exception {
            when(pullRequestService.getMyCompletedPullRequests(any())).thenThrow(error);

            mockMvc.perform(get("/api/pullrequests/mine/completed"))
                    .andExpect(status().isBadRequest());
        }

        @ParameterizedTest
        @MethodSource("io.github.pritamghosh.azuredashboard.controller.PullRequestControllerTest#rangeErrors")
        @DisplayName("Should map a range error emitted by the service to 400")
        void testGetCompletedWithEmittedRangeError_ReturnsBadRequest(RuntimeException error) throws Exception {
            when(pullRequestService.getMyCompletedPullRequests(any())).thenReturn(Mono.error(error));

            MvcResult result = startAsync(get("/api/pullrequests/mine/completed"));

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isBadRequest());
        }

        private Instant sixMonthsBefore(Instant instant) {
            return ZonedDateTime.ofInstant(instant, ZoneId.systemDefault()).minusMonths(6).toInstant();
        }
    }

    static Stream<RuntimeException> rangeErrors() {
        return Stream.of(new DateTimeException("out of range"), new ArithmeticException("overflow"));
    }

    @Nested
    @DisplayName("GET /api/dashboard")
    class GetDashboard {

        @ParameterizedTest
        @CsvSource({
                "'', true, true, false",
                "'?active=false&assigned=false&completed=true', false, false, true"
        })
        @DisplayName("Should pass the summary flags to the service")
        void testGetDashboardSummary_PassesFlags(
                String queryString, boolean active, boolean assigned, boolean completed) throws Exception {
            DashboardSummaryRequest expected = new DashboardSummaryRequest(active, assigned, completed);
            when(pullRequestService.getSummary(expected)).thenReturn(Mono.just(new DashboardSummaryDto(
                    2, 3, Instant.parse("2026-01-01T00:00:00Z"), 4, Instant.parse("2026-07-01T00:00:00Z"))));

            MvcResult result = startAsync(get("/api/dashboard/summary" + queryString));

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.myActiveCount").value(2))
                    .andExpect(jsonPath("$.myCompletedCount").value(3))
                    .andExpect(jsonPath("$.completedSince").value("2026-01-01T00:00:00Z"))
                    .andExpect(jsonPath("$.reviewCount").value(4))
                    .andExpect(jsonPath("$.lastRefreshed").value("2026-07-01T00:00:00Z"));

            verify(pullRequestService).getSummary(expected);
        }

        @Test
        @DisplayName("Should reject a non-boolean summary flag")
        void testGetDashboardSummaryWithInvalidFlag_ReturnsBadRequest() throws Exception {
            mockMvc.perform(get("/api/dashboard/summary").param("active", "maybe"))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(pullRequestService);
        }

        @Test
        @DisplayName("Should return the repository group summary")
        void testGetRepositoryGroups_ReturnsSummary() throws Exception {
            RepositoryGroupDto group = RepositoryGroupDto.of(
                    "Borders", 1, 2, List.<RepositoryCountDto>of());
            when(pullRequestService.getRepositoryGroupSummary())
                    .thenReturn(Mono.just(RepositoryGroupSummaryDto.of(List.of(group), null)));

            MvcResult result = startAsync(get("/api/dashboard/repository-groups"));

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.groups[0].groupName").value("Borders"))
                    .andExpect(jsonPath("$.groups[0].myCount").value(1))
                    .andExpect(jsonPath("$.groups[0].reviewCount").value(2))
                    .andExpect(jsonPath("$.groups[0].totalCount").value(3));
        }
    }
}
