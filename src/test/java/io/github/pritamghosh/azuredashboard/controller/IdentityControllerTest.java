/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.controller;

import io.github.pritamghosh.azuredashboard.model.IdentityDto;
import io.github.pritamghosh.azuredashboard.service.IdentityService;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import reactor.core.publisher.Mono;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(IdentityController.class)
@DisplayName("IdentityController Tests")
class IdentityControllerTest {

    private static final IdentityDto ALICE =
            new IdentityDto("alice-id", "Alice", "alice@example.com", "https://img/alice", "Developer", true);

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private IdentityService identityService;

    @Nested
    @DisplayName("GET /api/identities/{id}")
    class GetIdentityById {

        @Test
        @DisplayName("Should return the matching identity")
        void testGetIdentityById_ReturnsIdentity() throws Exception {
            when(identityService.getIdentityById("alice-id")).thenReturn(Mono.just(ALICE));

            MvcResult result = mockMvc.perform(get("/api/identities/alice-id"))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value("alice-id"))
                    .andExpect(jsonPath("$.displayName").value("Alice"))
                    .andExpect(jsonPath("$.email").value("alice@example.com"))
                    .andExpect(jsonPath("$.imageUrl").value("https://img/alice"))
                    .andExpect(jsonPath("$.jobTitle").value("Developer"))
                    .andExpect(jsonPath("$.active").value(true));

            verify(identityService).getIdentityById("alice-id");
        }

        @Test
        @DisplayName("Should return 404 when no identity matches")
        void testGetUnknownIdentity_ReturnsNotFound() throws Exception {
            when(identityService.getIdentityById("unknown")).thenReturn(Mono.empty());

            MvcResult result = mockMvc.perform(get("/api/identities/unknown"))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("GET /api/identities/search")
    class SearchIdentities {

        @Test
        @DisplayName("Should return identities matching the query")
        void testSearchIdentitiesWithQuery_ReturnsMatches() throws Exception {
            when(identityService.searchIdentities("ali")).thenReturn(Mono.just(List.of(ALICE)));

            MvcResult result = mockMvc.perform(get("/api/identities/search").param("query", "ali"))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].displayName").value("Alice"));

            verify(identityService).searchIdentities("ali");
        }

        @Test
        @DisplayName("Should default to a blank query")
        void testSearchIdentitiesWithoutQuery_UsesBlankQuery() throws Exception {
            when(identityService.searchIdentities("")).thenReturn(Mono.just(List.of()));

            MvcResult result = mockMvc.perform(get("/api/identities/search"))
                    .andExpect(request().asyncStarted())
                    .andReturn();

            mockMvc.perform(asyncDispatch(result))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$").isEmpty());

            verify(identityService).searchIdentities("");
        }
    }
}
