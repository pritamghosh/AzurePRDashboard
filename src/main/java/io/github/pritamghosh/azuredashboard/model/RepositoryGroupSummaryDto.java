/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

import java.util.List;

import lombok.Getter;

/**
 * Full response payload for GET /api/dashboard/repository-groups.
 *
 *<p>Contains:
 * - groups: named groups defined in azure.devops.repository-groups config,
 * only included if they contain at least one PR.
 * - ungrouped: repos that matched no configured prefix (shown as "Other"),
 * null if every repo belongs to a configured group.
 */
@Getter
public class RepositoryGroupSummaryDto {

    /**
     * Named groups from config, in config order.
     * Empty groups (no active PRs) are omitted.
     */
    private List<RepositoryGroupDto> groups;

    /**
     * Catch-all group for repositories that did not match any configured prefix.
     * Null when every active repository is covered by a configured group.
     */
    private RepositoryGroupDto ungrouped;

    private RepositoryGroupSummaryDto() {
    }

    /**
     * Creates the configured groups and optional catch-all group response.
     *
     * @param groups    configured groups containing active pull requests
     * @param ungrouped catch-all group, or {@code null} when no repositories are ungrouped
     * @return the repository-group summary
     */
    public static RepositoryGroupSummaryDto of(
            List<RepositoryGroupDto> groups,
            RepositoryGroupDto ungrouped) {
        RepositoryGroupSummaryDto dto = new RepositoryGroupSummaryDto();
        dto.groups = groups;
        dto.ungrouped = ungrouped;
        return dto;
    }
}
