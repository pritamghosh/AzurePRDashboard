/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.controller;

import io.github.pritamghosh.azuredashboard.config.DashboardUiProperties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UiConfigController.class)
@DisplayName("UiConfigController Tests")
class UiConfigControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DashboardUiProperties properties;

    @ParameterizedTest(name = "repositoryGroups={0}, completedPullRequests={1}")
    @CsvSource({
            "true, true",
            "true, false",
            "false, true",
            "false, false"
    })
    @DisplayName("GET /api/ui-config should return the configured feature flags")
    void testGetUiConfig_ReturnsFeatureFlags(boolean repositoryGroups, boolean completedPullRequests)
            throws Exception {
        when(properties.isRepositoryGroupsEnabled()).thenReturn(repositoryGroups);
        when(properties.isCompletedPullRequestsEnabled()).thenReturn(completedPullRequests);

        MvcResult result = mockMvc.perform(get("/api/ui-config"))
                .andExpect(request().asyncStarted())
                .andReturn();

        mockMvc.perform(asyncDispatch(result))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repositoryGroupsEnabled").value(repositoryGroups))
                .andExpect(jsonPath("$.completedPullRequestsEnabled").value(completedPullRequests));
    }
}
