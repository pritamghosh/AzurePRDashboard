package io.github.pritamghosh.azuredashboard.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequest;
import io.github.pritamghosh.azuredashboard.client.model.AzurePullRequestThread;
import io.github.pritamghosh.azuredashboard.context.CurrentUserContext;
import io.github.pritamghosh.azuredashboard.model.AddPullRequestCommentRequest;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentStatus;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentsDto;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

@ExtendWith(MockitoExtension.class)
@DisplayName("PullRequestCommentService Tests")
class PullRequestCommentServiceTest {

    private static final int PULL_REQUEST_ID = 42;
    private static final int THREAD_ID = 7;
    private static final String REPOSITORY_ID = "repo-guid";
    private static final String CONTENT = "Looks good";

    @Mock
    private AzureDevOpsClient client;

    @Mock
    private CurrentUserContext currentUserContext;

    @InjectMocks
    private PullRequestCommentService pullRequestCommentService;

    @Nested
    @DisplayName("getCommentsByPullRequestId")
    class GetCommentsByPullRequestId {

        @Test
        @DisplayName("Should keep explicit text threads including deleted comments and count thread statuses")
        void testGetCommentsByPullRequestId_ReturnsFilteredThreadsAndCounts() {
            AzurePullRequestThread.Comment likedComment =
                    comment(10, null, "text", "Active comment", false);
            likedComment.setUsersLiked(List.of(identity("Current user", null, "me-id")));
            List<AzurePullRequestThread> threads = List.of(
                    thread(1, "active", likedComment),
                    thread(2, "resolved", comment(20, null, "TEXT", "Resolved comment", false)),
                    thread(3, "fixed", comment(30, 0, "text", "Fixed comment", false)),
                    thread(4, "closed", comment(40, null, "text", "Closed comment", false)),
                    thread(5, "wontFix", comment(50, null, "text", "Won't fix comment", false)),
                    thread(6, "active", comment(60, null, "system", "Policy update", false)),
                    thread(8, "active", comment(80, null, "text", "Deleted comment", true)),
                    threadWithComments(9, "active", null),
                    thread(10, "active",
                            comment(100, null, "text", "Deleted parent", true),
                            comment(101, 100, "text", "Remaining reply", false)));
            stubPullRequestWithRepository();
            when(currentUserContext.getUserId()).thenReturn(Mono.just("me-id"));
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(threads));

            StepVerifier.create(pullRequestCommentService.getCommentsByPullRequestId(PULL_REQUEST_ID))
                    .assertNext(result -> assertSoftly(softly -> {
                        softly.assertThat(result.totalComments()).isEqualTo(6);
                        softly.assertThat(result.activeThreads()).isEqualTo(2);
                        softly.assertThat(result.resolvedThreads()).isEqualTo(3);
                        softly.assertThat(result.threads())
                                .extracting(PullRequestCommentsDto.CommentThread::id)
                                .containsExactly(1, 2, 3, 4, 5, 10);
                        softly.assertThat(result.threads().getFirst().comments().getFirst().likedByCurrentUser())
                                .isTrue();
                        softly.assertThat(result.threads().getFirst().comments().getFirst().likeCount())
                                .isEqualTo(1);
                        PullRequestCommentsDto.Comment deletedComment =
                                result.threads().getLast().comments().getFirst();
                        softly.assertThat(deletedComment.id()).isEqualTo(100);
                        softly.assertThat(deletedComment.deleted()).isTrue();
                    }))
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should nest replies under their parent and treat orphan replies as root comments")
        void testGetCommentsByPullRequestIdWithReplies_ReturnsNestedComments() {
            AzurePullRequestThread.Comment root = comment(1, null, "text", "Root", false);
            root.setAuthor(identity("Jane Doe", "https://example/jane.png"));
            root.getAuthor().setId("jane-id");
            AzurePullRequestThread.Comment reply = comment(2, 1, "text", "Reply", false);
            AzurePullRequestThread.Comment nestedReply = comment(3, 2, "text", "Nested reply", false);
            AzurePullRequestThread.Comment orphan = comment(4, 99, "text", "Orphan", false);
            AzurePullRequestThread.Comment deletedReply = comment(5, 1, "text", "Deleted reply", true);
            stubPullRequestWithRepository();
            when(currentUserContext.getUserId()).thenReturn(Mono.just("me-id"));
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(List.of(thread(
                            THREAD_ID, "active", root, reply, nestedReply, orphan, deletedReply))));

            StepVerifier.create(pullRequestCommentService.getCommentsByPullRequestId(PULL_REQUEST_ID))
                    .assertNext(result -> {
                        PullRequestCommentsDto.CommentThread thread = result.threads().getFirst();
                        PullRequestCommentsDto.Comment rootDto = thread.comments().getFirst();
                        PullRequestCommentsDto.Comment orphanDto = thread.comments().get(1);
                        assertSoftly(softly -> {
                            softly.assertThat(thread.id()).isEqualTo(THREAD_ID);
                            softly.assertThat(thread.status()).isEqualTo("active");
                            softly.assertThat(thread.comments())
                                    .extracting(PullRequestCommentsDto.Comment::id)
                                    .containsExactly(1, 4);
                            softly.assertThat(rootDto.author()).isEqualTo("Jane Doe");
                            softly.assertThat(rootDto.authorId()).isEqualTo("jane-id");
                            softly.assertThat(rootDto.authorImageUrl()).isEqualTo("https://example/jane.png");
                            softly.assertThat(rootDto.replies())
                                    .extracting(PullRequestCommentsDto.Comment::id)
                                    .containsExactly(2, 5);
                            softly.assertThat(rootDto.replies().get(1).deleted()).isTrue();
                            softly.assertThat(rootDto.replies().getFirst().replies())
                                    .extracting(PullRequestCommentsDto.Comment::id)
                                    .containsExactly(3);
                            softly.assertThat(orphanDto.author()).isEqualTo("Unknown");
                            softly.assertThat(orphanDto.authorId()).isNull();
                            softly.assertThat(orphanDto.authorImageUrl()).isNull();
                            softly.assertThat(orphanDto.parentCommentId()).isEqualTo(99);
                        });
                    })
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should sort parent comments and replies oldest first")
        void testGetCommentsByPullRequestIdWithTimestamps_SortsCommentsOldestFirst() {
            AzurePullRequestThread.Comment olderRoot =
                    commentAt(200, null, "Older root", "2026-12-01T10:00:00Z");
            AzurePullRequestThread.Comment newerRoot =
                    commentAt(202, 0, "Newer root", "2026-12-02T10:00:00Z");
            AzurePullRequestThread.Comment olderReply =
                    commentAt(204, 200, "Older reply", "2026-12-01T11:00:00Z");
            AzurePullRequestThread.Comment newerReply =
                    commentAt(203, 200, "Newer reply", "2026-12-01T12:00:00Z");
            AzurePullRequestThread.Comment latestRoot =
                    commentAt(210, null, "Latest root", "2026-12-03T10:00:00Z");
            stubPullRequestWithRepository();
            when(currentUserContext.getUserId()).thenReturn(Mono.just("me-id"));
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(List.of(
                            thread(20, "active", olderRoot, newerRoot, olderReply, newerReply),
                            thread(21, "active", latestRoot))));

            StepVerifier.create(pullRequestCommentService.getCommentsByPullRequestId(PULL_REQUEST_ID))
                    .assertNext(result -> {
                        assertThat(result.threads())
                                .extracting(PullRequestCommentsDto.CommentThread::id)
                                .containsExactly(21, 20);
                        List<PullRequestCommentsDto.Comment> rootComments = result.threads().get(1).comments();
                        assertThat(rootComments)
                                .extracting(PullRequestCommentsDto.Comment::id)
                                .containsExactly(200, 202);
                        assertThat(rootComments.getFirst().replies())
                                .extracting(PullRequestCommentsDto.Comment::id)
                                .containsExactly(204, 203);
                    })
                    .verifyComplete();
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.github.pritamghosh.azuredashboard.service.PullRequestCommentServiceTest#"
                + "pullRequestsWithoutRepositoryId")
        @DisplayName("Should fail without loading threads when repository ID is missing")
        void testGetCommentsByPullRequestIdWithoutRepositoryId_ThrowsIllegalState(
                String scenario,
                AzurePullRequest pullRequest) {
            when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.just(pullRequest));

            StepVerifier.create(pullRequestCommentService.getCommentsByPullRequestId(PULL_REQUEST_ID))
                    .expectErrorSatisfies(error -> assertThat(error)
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessage("Repository ID is missing for pull request " + PULL_REQUEST_ID))
                    .verify();

            verify(client, never()).getCommentThreadsByPullRequestId(anyString(), anyInt());
        }

        @Test
        @DisplayName("Should complete empty when the pull request is not returned")
        void testGetPullRequestByIdEmpty_CompletesEmpty() {
            when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.empty());

            StepVerifier.create(pullRequestCommentService.getCommentsByPullRequestId(PULL_REQUEST_ID))
                    .verifyComplete();

            verify(client, never()).getCommentThreadsByPullRequestId(anyString(), anyInt());
        }
    }

    @Nested
    @DisplayName("addCommentToPullRequest")
    class AddCommentToPullRequest {

        @Test
        @DisplayName("Should create a new comment thread when no thread ID is provided")
        void testAddCommentToPullRequestWithoutThreadId_CreatesThread() {
            stubPullRequestWithRepository();
            AzurePullRequestThread createdThread = thread(
                    THREAD_ID, "active", comment(10, 0, "text", CONTENT, false));
            when(client.createCommentThreadOnPullRequest(REPOSITORY_ID, PULL_REQUEST_ID, CONTENT))
                    .thenReturn(Mono.just(createdThread));
            when(client.getCommentThreadById(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID))
                    .thenReturn(Mono.just(createdThread));
            when(currentUserContext.getUserId()).thenReturn(Mono.just("me-id"));

            StepVerifier.create(pullRequestCommentService.addCommentToPullRequest(
                            new AddPullRequestCommentRequest(PULL_REQUEST_ID, null, CONTENT)))
                    .assertNext(result -> {
                        assertThat(result.id()).isEqualTo(THREAD_ID);
                        assertThat(result.comments()).extracting(PullRequestCommentsDto.Comment::content)
                                .containsExactly(CONTENT);
                    })
                    .verifyComplete();

            verify(client).createCommentThreadOnPullRequest(REPOSITORY_ID, PULL_REQUEST_ID, CONTENT);
            verify(client).getCommentThreadById(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID);
            verify(client, never()).getCommentThreadsByPullRequestId(anyString(), anyInt());
        }

        @Test
        @DisplayName("Should reply to the root comment of the requested thread")
        void testAddCommentToPullRequestWithThreadId_RepliesToRootComment() {
            AzurePullRequestThread target = thread(THREAD_ID, "active",
                    comment(11, 10, "text", "Reply", false),
                    comment(10, 0, "text", "Root", false));
            AzurePullRequestThread updatedThread = thread(THREAD_ID, "active",
                    comment(12, 10, "text", CONTENT, false),
                    comment(11, 10, "text", "Reply", false),
                    comment(10, 0, "text", "Root", false));
            stubPullRequestWithRepository();
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(List.of(thread(1, "active"), target)));
            when(client.addReplyToCommentThread(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, 10, CONTENT))
                    .thenReturn(Mono.empty());
            when(client.getCommentThreadById(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID))
                    .thenReturn(Mono.just(updatedThread));
            when(currentUserContext.getUserId()).thenReturn(Mono.just("me-id"));

            StepVerifier.create(pullRequestCommentService.addCommentToPullRequest(
                            new AddPullRequestCommentRequest(PULL_REQUEST_ID, THREAD_ID, CONTENT)))
                    .assertNext(result -> {
                        assertThat(result.id()).isEqualTo(THREAD_ID);
                        assertThat(result.comments()).hasSize(1);
                        assertThat(result.comments().getFirst().replies())
                                .extracting(PullRequestCommentsDto.Comment::content)
                                .contains(CONTENT);
                    })
                    .verifyComplete();

            verify(client).addReplyToCommentThread(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, 10, CONTENT);
            verify(client).getCommentThreadById(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID);
            verify(client, never()).createCommentThreadOnPullRequest(anyString(), anyInt(), anyString());
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.github.pritamghosh.azuredashboard.service.PullRequestCommentServiceTest#"
                + "invalidReplyTargets")
        @DisplayName("Should fail without replying when the reply target is invalid")
        void testAddCommentToPullRequestWithInvalidThread_ThrowsIllegalArgument(
                String scenario,
                List<AzurePullRequestThread> threads,
                String expectedMessage) {
            stubPullRequestWithRepository();
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(threads));
            when(currentUserContext.getUserId()).thenReturn(Mono.just("me-id"));

            StepVerifier.create(pullRequestCommentService.addCommentToPullRequest(
                            new AddPullRequestCommentRequest(PULL_REQUEST_ID, THREAD_ID, CONTENT)))
                    .expectErrorSatisfies(error -> assertThat(error)
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessage(expectedMessage))
                    .verify();

            verify(client, never()).addReplyToCommentThread(anyString(), anyInt(), anyInt(), anyInt(), anyString());
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.github.pritamghosh.azuredashboard.service.PullRequestCommentServiceTest#"
                + "pullRequestsWithoutRepositoryId")
        @DisplayName("Should fail without calling comment APIs when repository ID is missing")
        void testAddCommentToPullRequestWithoutRepositoryId_ThrowsIllegalState(
                String scenario,
                AzurePullRequest pullRequest) {
            when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.just(pullRequest));

            StepVerifier.create(pullRequestCommentService.addCommentToPullRequest(
                            new AddPullRequestCommentRequest(PULL_REQUEST_ID, null, CONTENT)))
                    .expectError(IllegalStateException.class)
                    .verify();

            verify(client, never()).createCommentThreadOnPullRequest(anyString(), anyInt(), anyString());
        }
    }

    @Nested
    @DisplayName("updateCommentThreadStatusByPullRequestId")
    class UpdateCommentThreadStatusByPullRequestId {

        @ParameterizedTest
        @EnumSource(PullRequestCommentStatus.class)
        @DisplayName("Should update the thread status using the pull request repository ID")
        void testUpdateCommentThreadStatusByPullRequestId_UpdatesStatus(PullRequestCommentStatus status) {
            stubPullRequestWithRepository();
            when(client.updateCommentThreadStatus(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, status))
                    .thenReturn(Mono.empty());

            StepVerifier.create(pullRequestCommentService.updateCommentThreadStatusByPullRequestId(
                            PULL_REQUEST_ID, THREAD_ID, status))
                    .verifyComplete();

            verify(client).updateCommentThreadStatus(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, status);
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.github.pritamghosh.azuredashboard.service.PullRequestCommentServiceTest#"
                + "pullRequestsWithoutRepositoryId")
        @DisplayName("Should fail without updating status when repository ID is missing")
        void testUpdateCommentThreadStatusWithoutRepositoryId_ThrowsIllegalState(
                String scenario,
                AzurePullRequest pullRequest) {
            when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.just(pullRequest));

            StepVerifier.create(pullRequestCommentService.updateCommentThreadStatusByPullRequestId(
                            PULL_REQUEST_ID, THREAD_ID, PullRequestCommentStatus.RESOLVED))
                    .expectError(IllegalStateException.class)
                    .verify();

            verify(client, never()).updateCommentThreadStatus(anyString(), anyInt(), anyInt(), any());
        }
    }

    @Nested
    @DisplayName("deleteCommentByPullRequestId")
    class DeleteCommentByPullRequestId {

        private static final int COMMENT_ID = 11;
        private static final String MY_ID = "me-id";

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.github.pritamghosh.azuredashboard.service.PullRequestCommentServiceTest#ownedComments")
        @DisplayName("Should delete a top-level comment or reply authored by the current user")
        void testDeleteOwnComment_DeletesComment(String scenario, AzurePullRequestThread.Comment comment) {
            stubPullRequestWithRepository();
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(List.of(thread(THREAD_ID, "active", comment))));
            when(currentUserContext.getUserId()).thenReturn(Mono.just(MY_ID));
            when(client.deleteCommentFromThread(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID))
                    .thenReturn(Mono.empty());
            when(client.getCommentThreadById(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID))
                    .thenReturn(Mono.just(thread(
                            THREAD_ID, "active", comment(COMMENT_ID, null, "text", "Deleted", true))));

            StepVerifier.create(pullRequestCommentService.deleteCommentByPullRequestId(
                            PULL_REQUEST_ID, THREAD_ID, COMMENT_ID))
                    .assertNext(result -> {
                        assertThat(result.id()).isEqualTo(THREAD_ID);
                        assertThat(result.comments().getFirst().deleted()).isTrue();
                    })
                    .verifyComplete();

            verify(client).deleteCommentFromThread(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID);
            verify(client).getCommentThreadById(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID);
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.github.pritamghosh.azuredashboard.service.PullRequestCommentServiceTest#"
                + "notOwnedComments")
        @DisplayName("Should refuse to delete a comment not authored by the current user")
        void testDeleteOtherUsersComment_ThrowsSecurityException(
                String scenario,
                AzurePullRequestThread.Comment comment) {
            stubPullRequestWithRepository();
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(List.of(thread(THREAD_ID, "active", comment))));
            when(currentUserContext.getUserId()).thenReturn(Mono.just(MY_ID));

            StepVerifier.create(pullRequestCommentService.deleteCommentByPullRequestId(
                            PULL_REQUEST_ID, THREAD_ID, COMMENT_ID))
                    .expectErrorSatisfies(error -> assertThat(error)
                            .isInstanceOf(SecurityException.class)
                            .hasMessage("Only the author can delete comment " + COMMENT_ID))
                    .verify();

            verify(client, never()).deleteCommentFromThread(anyString(), anyInt(), anyInt(), anyInt());
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.github.pritamghosh.azuredashboard.service.PullRequestCommentServiceTest#"
                + "missingDeleteTargets")
        @DisplayName("Should fail when the thread or comment cannot be found")
        void testDeleteMissingComment_ThrowsIllegalArgument(
                String scenario,
                List<AzurePullRequestThread> threads,
                String expectedMessage) {
            stubPullRequestWithRepository();
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(threads));
            when(currentUserContext.getUserId()).thenReturn(Mono.just(MY_ID));

            StepVerifier.create(pullRequestCommentService.deleteCommentByPullRequestId(
                            PULL_REQUEST_ID, THREAD_ID, COMMENT_ID))
                    .expectErrorSatisfies(error -> assertThat(error)
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessage(expectedMessage))
                    .verify();

            verify(client, never()).deleteCommentFromThread(anyString(), anyInt(), anyInt(), anyInt());
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.github.pritamghosh.azuredashboard.service.PullRequestCommentServiceTest#"
                + "pullRequestsWithoutRepositoryId")
        @DisplayName("Should fail without loading threads when repository ID is missing")
        void testDeleteCommentWithoutRepositoryId_ThrowsIllegalState(
                String scenario,
                AzurePullRequest pullRequest) {
            when(client.getPullRequestById(PULL_REQUEST_ID)).thenReturn(Mono.just(pullRequest));

            StepVerifier.create(pullRequestCommentService.deleteCommentByPullRequestId(
                            PULL_REQUEST_ID, THREAD_ID, COMMENT_ID))
                    .expectError(IllegalStateException.class)
                    .verify();

            verify(client, never()).getCommentThreadsByPullRequestId(anyString(), anyInt());
        }
    }

    @Nested
    @DisplayName("updateCommentByPullRequestId")
    class UpdateCommentByPullRequestId {

        private static final int COMMENT_ID = 11;
        private static final String MY_ID = "me-id";
        private static final String UPDATED_CONTENT = "Updated comment text";

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.github.pritamghosh.azuredashboard.service.PullRequestCommentServiceTest#ownedComments")
        @DisplayName("Should update a parent comment or reply authored by the current user")
        void testUpdateOwnComment_ReturnsUpdatedThread(
                String scenario,
                AzurePullRequestThread.Comment originalComment) {
            AzurePullRequestThread.Comment updatedComment =
                    authoredComment(COMMENT_ID, "ME-ID", false);
            updatedComment.setContent(UPDATED_CONTENT);
            stubPullRequestWithRepository();
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(List.of(thread(THREAD_ID, "active", originalComment))));
            when(currentUserContext.getUserId()).thenReturn(Mono.just(MY_ID));
            when(client.updateCommentInThread(
                    REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID, UPDATED_CONTENT))
                    .thenReturn(Mono.empty());
            when(client.getCommentThreadById(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID))
                    .thenReturn(Mono.just(thread(THREAD_ID, "active", updatedComment)));

            StepVerifier.create(pullRequestCommentService.updateCommentByPullRequestId(
                            PULL_REQUEST_ID, THREAD_ID, COMMENT_ID, UPDATED_CONTENT))
                    .assertNext(result -> {
                        assertThat(result.id()).isEqualTo(THREAD_ID);
                        assertThat(result.comments().getFirst().content()).isEqualTo(UPDATED_CONTENT);
                    })
                    .verifyComplete();

            verify(client).updateCommentInThread(
                    REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID, UPDATED_CONTENT);
            verify(client).getCommentThreadById(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID);
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("io.github.pritamghosh.azuredashboard.service.PullRequestCommentServiceTest#notOwnedComments")
        @DisplayName("Should refuse to update a comment not authored by the current user")
        void testUpdateOtherUsersComment_ThrowsSecurityException(
                String scenario,
                AzurePullRequestThread.Comment comment) {
            stubPullRequestWithRepository();
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(List.of(thread(THREAD_ID, "active", comment))));
            when(currentUserContext.getUserId()).thenReturn(Mono.just(MY_ID));

            StepVerifier.create(pullRequestCommentService.updateCommentByPullRequestId(
                            PULL_REQUEST_ID, THREAD_ID, COMMENT_ID, UPDATED_CONTENT))
                    .expectErrorSatisfies(error -> assertThat(error)
                            .isInstanceOf(SecurityException.class)
                            .hasMessage("Only the author can update comment " + COMMENT_ID))
                    .verify();

            verify(client, never()).updateCommentInThread(
                    anyString(), anyInt(), anyInt(), anyInt(), anyString());
        }

        @Test
        @DisplayName("Should fail when the comment cannot be found")
        void testUpdateMissingComment_ThrowsIllegalArgument() {
            stubPullRequestWithRepository();
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(List.of(thread(THREAD_ID, "active"))));
            when(currentUserContext.getUserId()).thenReturn(Mono.just(MY_ID));

            StepVerifier.create(pullRequestCommentService.updateCommentByPullRequestId(
                            PULL_REQUEST_ID, THREAD_ID, COMMENT_ID, UPDATED_CONTENT))
                    .expectErrorSatisfies(error -> assertThat(error)
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessage("Comment " + COMMENT_ID + " was not found in thread " + THREAD_ID))
                    .verify();

            verify(client, never()).updateCommentInThread(
                    anyString(), anyInt(), anyInt(), anyInt(), anyString());
        }
    }

    @Nested
    @DisplayName("like and unlike comments")
    class CommentLikes {

        private static final int COMMENT_ID = 15;
        private static final String MY_ID = "me-id";

        @Test
        @DisplayName("Should add a like reaction and return the updated comment")
        void testLikeComment_ReturnsUpdatedComment() {
            AzurePullRequestThread.Comment updatedComment = comment(15, null, "text", "Root", false);
            updatedComment.setUsersLiked(List.of(
                    identity("Other user", null, "other-id"),
                    identity("Current user", null, MY_ID)));
            when(currentUserContext.getUserId()).thenReturn(Mono.just(MY_ID));
            when(client.addLikeToComment(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID))
                    .thenReturn(Mono.empty());
            when(client.getCommentById(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID))
                    .thenReturn(Mono.just(updatedComment));

            StepVerifier.create(pullRequestCommentService.likeCommentByPullRequestId(
                            REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID))
                    .assertNext(result -> {
                        assertThat(result.likedByCurrentUser()).isTrue();
                        assertThat(result.likeCount()).isEqualTo(2);
                    })
                    .verifyComplete();

            verify(client).addLikeToComment(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID);
            verify(client).getCommentById(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID);
        }

        @Test
        @DisplayName("Should remove the like reaction and return the updated comment")
        void testUnlikeComment_ReturnsUpdatedComment() {
            AzurePullRequestThread.Comment updatedComment = comment(15, null, "text", "Root", false);
            updatedComment.setUsersLiked(List.of(identity("Other user", null, "other-id")));
            when(currentUserContext.getUserId()).thenReturn(Mono.just(MY_ID));
            when(client.removeLikeFromComment(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID))
                    .thenReturn(Mono.empty());
            when(client.getCommentById(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID))
                    .thenReturn(Mono.just(updatedComment));

            StepVerifier.create(pullRequestCommentService.unlikeCommentByPullRequestId(
                            REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID))
                    .assertNext(result -> {
                        assertThat(result.likedByCurrentUser()).isFalse();
                        assertThat(result.likeCount()).isEqualTo(1);
                    })
                    .verifyComplete();

            verify(client).removeLikeFromComment(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID);
            verify(client).getCommentById(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, COMMENT_ID);
        }
    }

    static Stream<Arguments> ownedComments() {
        AzurePullRequestThread.Comment rootComment = authoredComment(11, "ME-ID", false);
        rootComment.setParentCommentId(null);
        return Stream.of(
                Arguments.of("top-level comment", rootComment),
                Arguments.of("reply", authoredComment(11, "ME-ID", false)));
    }

    static Stream<Arguments> notOwnedComments() {
        return Stream.of(
                Arguments.of("authored by someone else", authoredComment(11, "other-id", false)),
                Arguments.of("author is missing", comment(11, 10, "text", "No author", false)));
    }

    static Stream<Arguments> missingDeleteTargets() {
        return Stream.of(
                Arguments.of("thread not found", List.of(thread(1, "active")),
                        "Comment thread " + THREAD_ID + " was not found on pull request " + PULL_REQUEST_ID),
                Arguments.of("comment not found", List.of(thread(THREAD_ID, "active")),
                        "Comment 11 was not found in thread " + THREAD_ID),
                Arguments.of("comment already deleted",
                        List.of(thread(THREAD_ID, "active", authoredComment(11, "me-id", true))),
                        "Comment 11 was not found in thread " + THREAD_ID));
    }

    private static AzurePullRequestThread.Comment authoredComment(int id, String authorId, boolean deleted) {
        AzurePullRequestThread.Comment comment = comment(id, 10, "text", "Reply", deleted);
        AzurePullRequest.Identity author = identity("Me", null);
        author.setId(authorId);
        comment.setAuthor(author);
        return comment;
    }

    private void stubPullRequestWithRepository() {
        when(client.getPullRequestById(PULL_REQUEST_ID))
                .thenReturn(Mono.just(pullRequestWithRepository(repository(REPOSITORY_ID))));
    }

    static Stream<Arguments> pullRequestsWithoutRepositoryId() {
        return Stream.of(
                Arguments.of("repository is null", pullRequestWithRepository(null)),
                Arguments.of("repository ID is null", pullRequestWithRepository(repository(null))));
    }

    static Stream<Arguments> invalidReplyTargets() {
        String notFound = "Comment thread " + THREAD_ID + " was not found on pull request " + PULL_REQUEST_ID;
        String noParent = "Comment thread " + THREAD_ID + " has no parent comment";
        return Stream.of(
                Arguments.of("thread not found", List.of(thread(1, "active")), notFound),
                Arguments.of("thread comments are null", List.of(threadWithComments(THREAD_ID, "active", null)),
                        noParent),
                Arguments.of("thread comments are empty", List.of(thread(THREAD_ID, "active")), noParent),
                Arguments.of("thread has only replies",
                        List.of(thread(THREAD_ID, "active", comment(11, 10, "text", "Reply", false))),
                        noParent));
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

    private static AzurePullRequestThread thread(int id, String status, AzurePullRequestThread.Comment... comments) {
        return threadWithComments(id, status, Arrays.asList(comments));
    }

    private static AzurePullRequestThread threadWithComments(
            int id,
            String status,
            List<AzurePullRequestThread.Comment> comments) {
        AzurePullRequestThread thread = new AzurePullRequestThread();
        thread.setId(id);
        thread.setStatus(status);
        thread.setComments(comments);
        return thread;
    }

    private static AzurePullRequestThread.Comment comment(
            int id,
            Integer parentCommentId,
            String commentType,
            String content,
            boolean deleted) {
        AzurePullRequestThread.Comment comment = new AzurePullRequestThread.Comment();
        comment.setId(id);
        comment.setParentCommentId(parentCommentId);
        comment.setCommentType(commentType);
        comment.setContent(content);
        comment.setDeleted(deleted);
        return comment;
    }

    private static AzurePullRequestThread.Comment commentAt(
            int id,
            Integer parentCommentId,
            String content,
            String publishedDate) {
        AzurePullRequestThread.Comment comment = comment(id, parentCommentId, "text", content, false);
        comment.setPublishedDate(Instant.parse(publishedDate));
        return comment;
    }

    private static AzurePullRequest.Identity identity(String displayName, String imageUrl) {
        AzurePullRequest.Identity identity = new AzurePullRequest.Identity();
        identity.setDisplayName(displayName);
        identity.setImageUrl(imageUrl);
        return identity;
    }

    private static AzurePullRequest.Identity identity(String displayName, String imageUrl, String id) {
        AzurePullRequest.Identity identity = identity(displayName, imageUrl);
        identity.setId(id);
        return identity;
    }
}
