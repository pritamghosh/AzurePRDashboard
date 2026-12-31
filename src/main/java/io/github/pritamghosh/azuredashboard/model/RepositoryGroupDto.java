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
 * A named group of repositories with aggregated PR counts.
 */
@Getter
public class RepositoryGroupDto {

    private String groupName;
    private int myCount;
    private int reviewCount;
    private int totalCount;
    private List<RepositoryCountDto> repositories;

    private RepositoryGroupDto() {
    }

    /**
     * Creates a repository group and calculates its combined pull request count.
     *
     * @param groupName    display name of the group
     * @param myCount      active pull requests created by the current user
     * @param reviewCount  active pull requests assigned to the current user for review
     * @param repositories per-repository count breakdowns
     * @return the repository group summary
     */
    public static RepositoryGroupDto of(String groupName, int myCount, int reviewCount,
                                        List<RepositoryCountDto> repositories) {
        RepositoryGroupDto dto = new RepositoryGroupDto();
        dto.groupName = groupName;
        dto.myCount = myCount;
        dto.reviewCount = reviewCount;
        dto.totalCount = myCount + reviewCount;
        dto.repositories = repositories;
        return dto;
    }
}
