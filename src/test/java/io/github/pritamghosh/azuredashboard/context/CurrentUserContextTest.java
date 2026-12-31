/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.context;

import io.github.pritamghosh.azuredashboard.client.AzureDevOpsClient;
import io.github.pritamghosh.azuredashboard.client.model.ConnectionData;
import io.github.pritamghosh.azuredashboard.config.AzureDevOpsProperties;
import io.github.pritamghosh.azuredashboard.model.UserDto;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("CurrentUserContext Tests")
class CurrentUserContextTest {

    @Mock
    private AzureDevOpsClient client;

    private CurrentUserContext context;

    @BeforeEach
    void setUp() {
        AzureDevOpsProperties properties = new AzureDevOpsProperties();
        properties.setOrganization("my-org");
        context = new CurrentUserContext(client, properties);
    }

    private static ConnectionData.AuthenticatedUser user(String id) {
        ConnectionData.AuthenticatedUser user = new ConnectionData.AuthenticatedUser();
        user.setId(id);
        user.setProviderDisplayName("Alice");
        user.setSubjectDescriptor("aad.descriptor");
        return user;
    }

    private void givenIdentity() {
        when(client.getCurrentUser()).thenReturn(Mono.just(user("alice-id")));
        when(client.getProjectId()).thenReturn(Mono.just("project-id"));
    }

    @Test
    @DisplayName("Should not call Azure DevOps before an identity is requested")
    void testConstruction_DoesNotCallClient() {
        verifyNoInteractions(client);
    }

    @Nested
    @DisplayName("Identity accessors")
    class Accessors {

        @BeforeEach
        void setUp() {
            givenIdentity();
        }

        @Test
        @DisplayName("Should return the user ID")
        void testGetUserId_ReturnsId() {
            StepVerifier.create(context.getUserId())
                    .expectNext("alice-id")
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should return the display name")
        void testGetDisplayName_ReturnsName() {
            StepVerifier.create(context.getDisplayName())
                    .expectNext("Alice")
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should return the project ID")
        void testGetProjectId_ReturnsProjectId() {
            StepVerifier.create(context.getProjectId())
                    .expectNext("project-id")
                    .verifyComplete();
        }

        @Test
        @DisplayName("Should return user info with the avatar URL")
        void testGetUserInfo_ReturnsUserDto() {
            StepVerifier.create(context.getUserInfo())
                    .expectNext(new UserDto("alice-id", "Alice",
                            "https://dev.azure.com/my-org/_apis/GraphProfile/MemberAvatars/aad.descriptor"))
                    .verifyComplete();
        }
    }

    @Nested
    @DisplayName("Caching")
    class Caching {

        @Test
        @DisplayName("Should resolve the identity only once")
        void testRepeatedLookups_UseCachedIdentity() {
            givenIdentity();

            StepVerifier.create(context.getUserId()).expectNext("alice-id").verifyComplete();
            StepVerifier.create(context.getProjectId()).expectNext("project-id").verifyComplete();

            verify(client).getCurrentUser();
            verify(client).getProjectId();
        }

        @Test
        @DisplayName("Should resolve the identity again after invalidation")
        void testInvalidate_RefetchesIdentity() {
            when(client.getCurrentUser())
                    .thenReturn(Mono.just(user("alice-id")), Mono.just(user("bob-id")));
            when(client.getProjectId()).thenReturn(Mono.just("project-id"));

            StepVerifier.create(context.getUserId()).expectNext("alice-id").verifyComplete();
            context.invalidate();
            StepVerifier.create(context.getUserId()).expectNext("bob-id").verifyComplete();

            verify(client, times(2)).getCurrentUser();
            verify(client, times(2)).getProjectId();
        }

        @Test
        @DisplayName("Should not cache a failed lookup")
        void testFailedLookup_IsRetried() {
            when(client.getCurrentUser())
                    .thenReturn(Mono.error(new IllegalStateException("boom")), Mono.just(user("alice-id")));
            when(client.getProjectId()).thenReturn(Mono.just("project-id"));

            StepVerifier.create(context.getUserId())
                    .expectErrorMessage("boom")
                    .verify();
            StepVerifier.create(context.getUserId())
                    .expectNext("alice-id")
                    .verifyComplete();

            verify(client, times(2)).getCurrentUser();
        }
    }
}
