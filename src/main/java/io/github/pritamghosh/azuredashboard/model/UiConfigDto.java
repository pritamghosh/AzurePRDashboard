/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

/**
 * Feature toggles returned to the dashboard frontend.
 *
 * @param repositoryGroupsEnabled      whether repository group summaries are enabled
 * @param completedPullRequestsEnabled whether completed pull requests are enabled
 */
public record UiConfigDto(
        boolean repositoryGroupsEnabled,
        boolean completedPullRequestsEnabled) {
}
