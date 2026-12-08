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
import io.github.pritamghosh.azuredashboard.model.AddPullRequestCommentRequest;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentStatus;
import io.github.pritamghosh.azuredashboard.model.PullRequestCommentsDto;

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

    @InjectMocks
    private PullRequestCommentService pullRequestCommentService;

    @Nested
    @DisplayName("getCommentsByPullRequestId")
    class GetCommentsByPullRequestId {

        @Test
        @DisplayName("Should keep only explicit text comment threads and count active and resolved threads")
        void testGetCommentsByPullRequestId_ReturnsFilteredThreadsAndCounts() {
            List<AzurePullRequestThread> threads = List.of(
                    thread(1, "active", comment(10, null, "text", "Active comment", false)),
                    thread(2, "resolved", comment(20, null, "TEXT", "Resolved comment", false)),
                    thread(3, "fixed", comment(30, 0, "text", "Fixed comment", false)),
                    thread(4, "closed", comment(40, null, "text", "Closed comment", false)),
                    thread(5, "wontFix", comment(50, null, "text", "Won't fix comment", false)),
                    thread(6, "active", comment(60, null, "system", "Policy update", false)),
                    thread(8, "active", comment(80, null, "text", "Deleted comment", true)),
                    threadWithComments(9, "active", null));
            stubPullRequestWithRepository();
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(threads));

            StepVerifier.create(pullRequestCommentService.getCommentsByPullRequestId(PULL_REQUEST_ID))
                    .assertNext(result -> assertSoftly(softly -> {
                        softly.assertThat(result.totalComments()).isEqualTo(5);
                        softly.assertThat(result.activeThreads()).isEqualTo(1);
                        softly.assertThat(result.resolvedThreads()).isEqualTo(3);
                        softly.assertThat(result.threads())
                                .extracting(PullRequestCommentsDto.CommentThread::id)
                                .containsExactly(1, 2, 3, 4, 5);
                    }))
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should nest replies under their parent and treat orphan replies as root comments")
        void testGetCommentsByPullRequestIdWithReplies_ReturnsNestedComments() {
            AzurePullRequestThread.Comment root = comment(1, null, "text", "Root", false);
            root.setAuthor(identity("Jane Doe", "https://example/jane.png"));
            AzurePullRequestThread.Comment reply = comment(2, 1, "text", "Reply", false);
            AzurePullRequestThread.Comment nestedReply = comment(3, 2, "text", "Nested reply", false);
            AzurePullRequestThread.Comment orphan = comment(4, 99, "text", "Orphan", false);
            stubPullRequestWithRepository();
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(List.of(thread(THREAD_ID, "active", root, reply, nestedReply, orphan))));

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
                            softly.assertThat(rootDto.authorImageUrl()).isEqualTo("https://example/jane.png");
                            softly.assertThat(rootDto.replies())
                                    .extracting(PullRequestCommentsDto.Comment::id)
                                    .containsExactly(2);
                            softly.assertThat(rootDto.replies().getFirst().replies())
                                    .extracting(PullRequestCommentsDto.Comment::id)
                                    .containsExactly(3);
                            softly.assertThat(orphanDto.author()).isEqualTo("Unknown");
                            softly.assertThat(orphanDto.authorImageUrl()).isNull();
                            softly.assertThat(orphanDto.parentCommentId()).isEqualTo(99);
                        });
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
            when(client.createCommentThreadOnPullRequest(REPOSITORY_ID, PULL_REQUEST_ID, CONTENT))
                    .thenReturn(Mono.empty());

            StepVerifier.create(pullRequestCommentService.addCommentToPullRequest(
                            new AddPullRequestCommentRequest(PULL_REQUEST_ID, null, CONTENT)))
                    .verifyComplete();

            verify(client).createCommentThreadOnPullRequest(REPOSITORY_ID, PULL_REQUEST_ID, CONTENT);
            verify(client, never()).getCommentThreadsByPullRequestId(anyString(), anyInt());
        }

        @Test
        @DisplayName("Should reply to the root comment of the requested thread")
        void testAddCommentToPullRequestWithThreadId_RepliesToRootComment() {
            AzurePullRequestThread target = thread(THREAD_ID, "active",
                    comment(11, 10, "text", "Reply", false),
                    comment(10, 0, "text", "Root", false));
            stubPullRequestWithRepository();
            when(client.getCommentThreadsByPullRequestId(REPOSITORY_ID, PULL_REQUEST_ID))
                    .thenReturn(Mono.just(List.of(thread(1, "active"), target)));
            when(client.addReplyToCommentThread(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, 10, CONTENT))
                    .thenReturn(Mono.empty());

            StepVerifier.create(pullRequestCommentService.addCommentToPullRequest(
                            new AddPullRequestCommentRequest(PULL_REQUEST_ID, THREAD_ID, CONTENT)))
                    .verifyComplete();

            verify(client).addReplyToCommentThread(REPOSITORY_ID, PULL_REQUEST_ID, THREAD_ID, 10, CONTENT);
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

    private static AzurePullRequest.Identity identity(String displayName, String imageUrl) {
        AzurePullRequest.Identity identity = new AzurePullRequest.Identity();
        identity.setDisplayName(displayName);
        identity.setImageUrl(imageUrl);
        return identity;
    }
}
