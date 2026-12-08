package io.github.pritamghosh.azuredashboard.controller;

import io.github.pritamghosh.azuredashboard.model.WorkItemDto;
import io.github.pritamghosh.azuredashboard.service.PullRequestWorkItemService;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import reactor.core.publisher.Mono;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PullRequestWorkItemController.class)
@DisplayName("PullRequestWorkItemController Tests")
class PullRequestWorkItemControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PullRequestWorkItemService pullRequestWorkItemService;

    @Test
    @DisplayName("Should return linked work items for a pull request")
    void testGetWorkItemsByPullRequestId_ReturnsWorkItems() throws Exception {
        when(pullRequestWorkItemService.getWorkItemsByPullRequestId(42)).thenReturn(Mono.just(List.of(
                new WorkItemDto(7, "Fix login", "Bug", "Active", "https://example/7"))));

        MvcResult result = mockMvc.perform(get("/api/pullrequests/42/workitems"))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(result))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(7))
                .andExpect(jsonPath("$[0].title").value("Fix login"))
                .andExpect(jsonPath("$[0].workItemType").value("Bug"))
                .andExpect(jsonPath("$[0].state").value("Active"))
                .andExpect(jsonPath("$[0].url").value("https://example/7"));

        verify(pullRequestWorkItemService).getWorkItemsByPullRequestId(42);
    }

    @Test
    @DisplayName("Should return an empty array when the pull request has no linked work items")
    void testGetWorkItemsByPullRequestIdWithNoWorkItems_ReturnsEmptyArray() throws Exception {
        when(pullRequestWorkItemService.getWorkItemsByPullRequestId(42)).thenReturn(Mono.just(List.of()));

        MvcResult result = mockMvc.perform(get("/api/pullrequests/42/workitems"))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(result))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("Should reject a non-numeric pull request ID")
    void testGetWorkItemsByNonNumericPullRequestId_ReturnsBadRequest() throws Exception {
        mockMvc.perform(get("/api/pullrequests/abc/workitems"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(pullRequestWorkItemService);
    }
}
