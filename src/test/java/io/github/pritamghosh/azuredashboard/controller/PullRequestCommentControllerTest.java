package io.github.pritamghosh.azuredashboard.controller;

import io.github.pritamghosh.azuredashboard.model.AddPullRequestCommentRequest;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentStatus;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentsDto;
import io.github.pritamghosh.azuredashboard.service.PullRequestCommentService;

import java.time.Instant;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
                    2, "Done", "Bob", "bob-id", null, Instant.parse("2026-12-08T10:00:00Z"),
                    1, false, false, 0, List.of());
            PullRequestCommentsDto.Comment root = new PullRequestCommentsDto.Comment(
                    1, "Please fix", "Alice", "alice-id", "https://img/alice",
                    Instant.parse("2026-12-08T09:00:00Z"), null, false, true, 2, List.of(reply));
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
                    .andExpect(jsonPath("$.threads[0].comments[0].authorId").value("alice-id"))
                    .andExpect(jsonPath("$.threads[0].comments[0].publishedDate")
                            .value("2026-12-08T09:00:00Z"))
                    .andExpect(jsonPath("$.threads[0].comments[0].likedByCurrentUser").value(true))
                    .andExpect(jsonPath("$.threads[0].comments[0].likeCount").value(2))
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
        @DisplayName("Should create a new comment thread and return it")
        void testAddCommentWithoutThreadId_ReturnsUpdatedThread() throws Exception {
            AddPullRequestCommentRequest expected = new AddPullRequestCommentRequest(42, null, "New comment");
            PullRequestCommentsDto.Comment comment = new PullRequestCommentsDto.Comment(
                    11, "New comment", "Alice", "alice-id", null, Instant.parse("2026-12-08T10:00:00Z"),
                    0, false, false, 0, List.of());
            PullRequestCommentsDto.CommentThread updatedThread =
                    new PullRequestCommentsDto.CommentThread(10, "active", List.of(comment));
            when(pullRequestCommentService.addCommentToPullRequest(expected)).thenReturn(Mono.just(updatedThread));

            MvcResult result = mockMvc.perform(post("/api/pullrequests/comments")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"pullRequestId": 42, "content": "New comment"}
                                    """))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(10))
                    .andExpect(jsonPath("$.comments[0].content").value("New comment"));

            verify(pullRequestCommentService).addCommentToPullRequest(expected);
        }

        @Test
        @DisplayName("Should reply to an existing thread and return it")
        void testAddCommentWithThreadId_ReturnsUpdatedThread() throws Exception {
            AddPullRequestCommentRequest expected = new AddPullRequestCommentRequest(42, 10, "Reply");
            PullRequestCommentsDto.Comment reply = new PullRequestCommentsDto.Comment(
                    12, "Reply", "Alice", "alice-id", null, Instant.parse("2026-12-08T10:01:00Z"),
                    11, false, false, 0, List.of());
            PullRequestCommentsDto.Comment root = new PullRequestCommentsDto.Comment(
                    11, "Original", "Bob", "bob-id", null, Instant.parse("2026-12-08T09:00:00Z"),
                    0, false, false, 0, List.of(reply));
            PullRequestCommentsDto.CommentThread updatedThread =
                    new PullRequestCommentsDto.CommentThread(10, "active", List.of(root));
            when(pullRequestCommentService.addCommentToPullRequest(expected)).thenReturn(Mono.just(updatedThread));

            MvcResult result = mockMvc.perform(post("/api/pullrequests/comments")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"pullRequestId": 42, "threadId": 10, "content": "Reply"}
                                    """))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(10))
                    .andExpect(jsonPath("$.comments[0].replies[0].content").value("Reply"));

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

    @Nested
    @DisplayName("DELETE /api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}")
    class DeleteCommentByPullRequestId {

        @Test
        @DisplayName("Should delete the comment and return the updated thread")
        void testDeleteComment_ReturnsUpdatedThread() throws Exception {
            PullRequestCommentsDto.Comment deletedComment = new PullRequestCommentsDto.Comment(
                    3, "Comment deleted", "Unknown", null, null, Instant.parse("2026-12-08T10:00:00Z"),
                    null, true, false, 0, List.of());
            PullRequestCommentsDto.CommentThread updatedThread =
                    new PullRequestCommentsDto.CommentThread(10, "active", List.of(deletedComment));
            when(pullRequestCommentService.deleteCommentByPullRequestId(42, 10, 3))
                    .thenReturn(Mono.just(updatedThread));

            MvcResult result = mockMvc.perform(delete("/api/pullrequests/42/comments/10/3"))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(10))
                    .andExpect(jsonPath("$.comments[0].deleted").value(true));

            verify(pullRequestCommentService).deleteCommentByPullRequestId(42, 10, 3);
        }

        @ParameterizedTest(name = "pullRequestId={0}, threadId={1}, commentId={2}")
        @CsvSource({"0, 10, 3", "42, 0, 3", "42, 10, 0", "-1, 10, 3"})
        @DisplayName("Should reject non-positive IDs without calling the service")
        void testDeleteCommentWithNonPositiveIds_ReturnsBadRequest(int pullRequestId, int threadId, int commentId)
                throws Exception {
            mockMvc.perform(delete("/api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}",
                                   pullRequestId, threadId, commentId))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(pullRequestCommentService);
        }

        @ParameterizedTest(name = "{0} -> {1}")
        @MethodSource("io.github.pritamghosh.azuredashboard.controller.PullRequestCommentControllerTest#"
                + "deleteServiceErrors")
        @DisplayName("Should map service errors to HTTP statuses")
        void testDeleteCommentServiceError_ReturnsMappedStatus(RuntimeException error, int expectedStatus)
                throws Exception {
            when(pullRequestCommentService.deleteCommentByPullRequestId(42, 10, 3)).thenReturn(Mono.error(error));

            MvcResult result = mockMvc.perform(delete("/api/pullrequests/42/comments/10/3"))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().is(expectedStatus));
        }
    }

    @Nested
    @DisplayName("PATCH /api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}")
    class UpdateCommentByPullRequestId {

        @Test
        @DisplayName("Should update the comment and return the updated thread")
        void testUpdateComment_ReturnsUpdatedThread() throws Exception {
            PullRequestCommentsDto.Comment updatedComment = new PullRequestCommentsDto.Comment(
                    3, "Updated text", "Alice", "alice-id", null, Instant.parse("2026-12-08T10:00:00Z"),
                    null, false, false, 0, List.of());
            PullRequestCommentsDto.CommentThread updatedThread =
                    new PullRequestCommentsDto.CommentThread(10, "active", List.of(updatedComment));
            when(pullRequestCommentService.updateCommentByPullRequestId(42, 10, 3, "Updated text"))
                    .thenReturn(Mono.just(updatedThread));

            MvcResult result = mockMvc.perform(patch("/api/pullrequests/42/comments/10/3")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"content": "Updated text"}
                                    """))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(10))
                    .andExpect(jsonPath("$.comments[0].content").value("Updated text"));

            verify(pullRequestCommentService).updateCommentByPullRequestId(42, 10, 3, "Updated text");
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
            "{\"content\": \"   \"}",
            "{}"
        })
        @DisplayName("Should reject a blank or missing comment body")
        void testUpdateCommentWithInvalidContent_ReturnsBadRequest(String body) throws Exception {
            mockMvc.perform(patch("/api/pullrequests/42/comments/10/3")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(pullRequestCommentService);
        }

        @Test
        @DisplayName("Should reject non-positive comment IDs")
        void testUpdateCommentWithNonPositiveId_ReturnsBadRequest() throws Exception {
            mockMvc.perform(patch("/api/pullrequests/42/comments/10/0")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"content": "Updated text"}
                                    """))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(pullRequestCommentService);
        }

        @ParameterizedTest(name = "{0} -> {1}")
        @MethodSource("io.github.pritamghosh.azuredashboard.controller.PullRequestCommentControllerTest#"
                + "updateServiceErrors")
        @DisplayName("Should map update service errors to HTTP statuses")
        void testUpdateCommentServiceError_ReturnsMappedStatus(RuntimeException error, int expectedStatus)
                throws Exception {
            when(pullRequestCommentService.updateCommentByPullRequestId(42, 10, 3, "Updated text"))
                    .thenReturn(Mono.error(error));

            MvcResult result = mockMvc.perform(patch("/api/pullrequests/42/comments/10/3")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"content": "Updated text"}
                                    """))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().is(expectedStatus));
        }
    }

    @Nested
    @DisplayName("Like and unlike Azure DevOps comments")
    class CommentLikes {

        @Test
        @DisplayName("Should like a comment and return its updated details")
        void testLikeComment_ReturnsUpdatedComment() throws Exception {
            PullRequestCommentsDto.Comment updatedComment = new PullRequestCommentsDto.Comment(
                    3, "Looks good", "Alice", "alice-id", null, Instant.parse("2026-12-08T10:00:00Z"),
                    null, false, true, 1, List.of());
            when(pullRequestCommentService.likeCommentByPullRequestId("repo-guid", 42, 10, 3))
                    .thenReturn(Mono.just(updatedComment));

            MvcResult result = mockMvc.perform(put("/api/pullrequests/42/comments/10/3/like")
                            .param("repositoryId", "repo-guid"))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(3))
                    .andExpect(jsonPath("$.likedByCurrentUser").value(true))
                    .andExpect(jsonPath("$.likeCount").value(1));

            verify(pullRequestCommentService).likeCommentByPullRequestId("repo-guid", 42, 10, 3);
        }

        @Test
        @DisplayName("Should unlike a comment and return its updated details")
        void testUnlikeComment_ReturnsUpdatedComment() throws Exception {
            PullRequestCommentsDto.Comment updatedComment = new PullRequestCommentsDto.Comment(
                    3, "Looks good", "Alice", "alice-id", null, Instant.parse("2026-12-08T10:00:00Z"),
                    null, false, false, 0, List.of());
            when(pullRequestCommentService.unlikeCommentByPullRequestId("repo-guid", 42, 10, 3))
                    .thenReturn(Mono.just(updatedComment));

            MvcResult result = mockMvc.perform(delete("/api/pullrequests/42/comments/10/3/like")
                            .param("repositoryId", "repo-guid"))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(3))
                    .andExpect(jsonPath("$.likedByCurrentUser").value(false))
                    .andExpect(jsonPath("$.likeCount").value(0));

            verify(pullRequestCommentService).unlikeCommentByPullRequestId("repo-guid", 42, 10, 3);
        }

        @ParameterizedTest(name = "pullRequestId={0}, threadId={1}, commentId={2}")
        @CsvSource({"0, 10, 3", "42, 0, 3", "42, 10, 0"})
        @DisplayName("Should reject non-positive IDs")
        void testLikeCommentWithNonPositiveIds_ReturnsBadRequest(
                int pullRequestId,
                int threadId,
                int commentId) throws Exception {
            mockMvc.perform(put("/api/pullrequests/{pullRequestId}/comments/{threadId}/{commentId}/like",
                                pullRequestId, threadId, commentId))
                    .andExpect(status().isBadRequest());

            verifyNoInteractions(pullRequestCommentService);
        }
    }

    static Stream<Arguments> deleteServiceErrors() {
        return Stream.of(
                Arguments.of(new IllegalArgumentException("Comment 3 was not found in thread 10"), 400),
                Arguments.of(new SecurityException("Only the author can delete comment 3"), 403));
    }

    static Stream<Arguments> updateServiceErrors() {
        return Stream.of(
                Arguments.of(new IllegalArgumentException("Comment 3 was not found in thread 10"), 400),
                Arguments.of(new SecurityException("Only the author can update comment 3"), 403));
    }
}
