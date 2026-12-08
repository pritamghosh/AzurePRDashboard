package io.github.pritamghosh.azuredashboard.controller;

import io.github.pritamghosh.azuredashboard.model.AddPullRequestCommentRequest;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentStatus;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentsDto;
import io.github.pritamghosh.azuredashboard.service.PullRequestCommentService;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import reactor.core.publisher.Mono;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PullRequestCommentController.class)
@DisplayName("PullRequestCommentController Tests")
class PullRequestCommentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PullRequestCommentService pullRequestCommentService;

    @Nested
    @DisplayName("GET /api/pullrequests/{pullRequestId}/comments")
    class GetCommentsByPullRequestId {

        @Test
        @DisplayName("Should return comment threads and status counts")
        void testGetCommentsByPullRequestId_ReturnsComments() throws Exception {
            PullRequestCommentsDto.Comment reply = new PullRequestCommentsDto.Comment(
                    2, "Done", "Bob", null, 1, false, List.of());
            PullRequestCommentsDto.Comment root = new PullRequestCommentsDto.Comment(
                    1, "Please fix", "Alice", "https://img/alice", null, false, List.of(reply));
            PullRequestCommentsDto comments = new PullRequestCommentsDto(
                    1, 1, 0, List.of(new PullRequestCommentsDto.CommentThread(10, "active", List.of(root))));
            when(pullRequestCommentService.getCommentsByPullRequestId(42)).thenReturn(Mono.just(comments));

            MvcResult result = mockMvc.perform(get("/api/pullrequests/42/comments"))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalComments").value(1))
                    .andExpect(jsonPath("$.activeThreads").value(1))
                    .andExpect(jsonPath("$.resolvedThreads").value(0))
                    .andExpect(jsonPath("$.threads[0].id").value(10))
                    .andExpect(jsonPath("$.threads[0].status").value("active"))
                    .andExpect(jsonPath("$.threads[0].comments[0].content").value("Please fix"))
                    .andExpect(jsonPath("$.threads[0].comments[0].author").value("Alice"))
                    .andExpect(jsonPath("$.threads[0].comments[0].authorImageUrl").value("https://img/alice"))
                    .andExpect(jsonPath("$.threads[0].comments[0].replies[0].content").value("Done"));

            verify(pullRequestCommentService).getCommentsByPullRequestId(42);
        }

        @Test
        @DisplayName("Should reject a non-numeric pull request ID")
        void testGetCommentsByNonNumericPullRequestId_ReturnsBadRequest() throws Exception {
            mockMvc.perform(get("/api/pullrequests/abc/comments"))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(pullRequestCommentService);
        }
    }

    @Nested
    @DisplayName("POST /api/pullrequests/comments")
    class AddCommentToPullRequest {

        @Test
        @DisplayName("Should create a new comment thread when threadId is omitted")
        void testAddCommentWithoutThreadId_ReturnsNoContent() throws Exception {
            AddPullRequestCommentRequest expected = new AddPullRequestCommentRequest(42, null, "New comment");
            when(pullRequestCommentService.addCommentToPullRequest(expected)).thenReturn(Mono.empty());

            MvcResult result = mockMvc.perform(post("/api/pullrequests/comments")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"pullRequestId": 42, "content": "New comment"}
                                    """))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isNoContent());

            verify(pullRequestCommentService).addCommentToPullRequest(expected);
        }

        @Test
        @DisplayName("Should reply to an existing thread when threadId is supplied")
        void testAddCommentWithThreadId_ReturnsNoContent() throws Exception {
            AddPullRequestCommentRequest expected = new AddPullRequestCommentRequest(42, 10, "Reply");
            when(pullRequestCommentService.addCommentToPullRequest(expected)).thenReturn(Mono.empty());

            MvcResult result = mockMvc.perform(post("/api/pullrequests/comments")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"pullRequestId": 42, "threadId": 10, "content": "Reply"}
                                    """))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isNoContent());

            verify(pullRequestCommentService).addCommentToPullRequest(expected);
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
            "{\"pullRequestId\": 0, \"content\": \"text\"}",
            "{\"pullRequestId\": -1, \"content\": \"text\"}",
            "{\"pullRequestId\": 42, \"threadId\": 0, \"content\": \"text\"}",
            "{\"pullRequestId\": 42}",
            "{\"pullRequestId\": 42, \"content\": \"   \"}"
        })
        @DisplayName("Should reject invalid comment requests without calling the service")
        void testAddCommentWithInvalidRequest_ReturnsBadRequest(String body) throws Exception {
            mockMvc.perform(post("/api/pullrequests/comments")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(pullRequestCommentService);
        }

        @Test
        @DisplayName("Should map service IllegalArgumentException to 400 Bad Request")
        void testAddCommentWithUnknownThread_ReturnsBadRequest() throws Exception {
            when(pullRequestCommentService.addCommentToPullRequest(any()))
                    .thenReturn(Mono.error(new IllegalArgumentException(
                            "Comment thread 99 was not found on pull request 42")));

            MvcResult result = mockMvc.perform(post("/api/pullrequests/comments")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"pullRequestId": 42, "threadId": 99, "content": "Reply"}
                                    """))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isBadRequest());
        }
    }

    @Nested
    @DisplayName("PATCH /api/pullrequests/{pullRequestId}/comments/{threadId}/status")
    class UpdateCommentThreadStatusByPullRequestId {

        @ParameterizedTest(name = "status={0}")
        @EnumSource(PullRequestCommentStatus.class)
        @DisplayName("Should update the thread status")
        void testUpdateThreadStatus_ReturnsNoContent(PullRequestCommentStatus status) throws Exception {
            when(pullRequestCommentService.updateCommentThreadStatusByPullRequestId(42, 10, status))
                    .thenReturn(Mono.empty());

            MvcResult result = mockMvc.perform(patch("/api/pullrequests/42/comments/10/status")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\": \"" + status.name() + "\"}"))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isNoContent());

            verify(pullRequestCommentService).updateCommentThreadStatusByPullRequestId(42, 10, status);
        }

        @ParameterizedTest(name = "pullRequestId={0}, threadId={1}")
        @CsvSource({"0, 10", "42, 0", "-1, 10", "42, -5"})
        @DisplayName("Should reject non-positive pull request or thread IDs")
        void testUpdateThreadStatusWithNonPositiveIds_ReturnsBadRequest(int pullRequestId, int threadId)
                throws Exception {
            mockMvc.perform(patch("/api/pullrequests/{pullRequestId}/comments/{threadId}/status",
                                  pullRequestId, threadId)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"status": "RESOLVED"}
                                    """))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(pullRequestCommentService);
        }

        @Test
        @DisplayName("Should reject a request without status")
        void testUpdateThreadStatusWithoutStatus_ReturnsBadRequest() throws Exception {
            mockMvc.perform(patch("/api/pullrequests/42/comments/10/status")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(pullRequestCommentService);
        }
    }
}
