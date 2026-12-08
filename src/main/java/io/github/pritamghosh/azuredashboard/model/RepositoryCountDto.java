/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

import lombok.Getter;

/**
 * PR count breakdown for a single repository within a group.
 *
 *<p>Returned as part of {@code RepositoryGroupDto.repositories}.
 */
@Getter
public class RepositoryCountDto {

    private String repositoryName;

    /**
     * PRs in this repo created by the authenticated user.
     */
    private int myCount;

    /**
     * PRs in this repo where the authenticated user is a reviewer.
     */
    private int reviewCount;

    /**
     * Combined count of user-created and review-assigned pull requests.
     */
    private int totalCount;

    /**
     * Creates a repository count breakdown and calculates its total.
     *
     * @param repositoryName repository display name
     * @param myCount        active pull requests created by the current user
     * @param reviewCount    active pull requests assigned to the current user for review
     * @return a repository breakdown with a calculated total.
     */
    public static RepositoryCountDto of(String repositoryName, int myCount, int reviewCount) {
        RepositoryCountDto dto = new RepositoryCountDto();
        dto.repositoryName = repositoryName;
        dto.myCount = myCount;
        dto.reviewCount = reviewCount;
        dto.totalCount = myCount + reviewCount;
        return dto;
    }
}
