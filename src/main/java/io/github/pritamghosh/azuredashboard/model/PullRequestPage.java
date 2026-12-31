/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

import java.util.List;

/**
 * A page of completed pull requests.
 *
 * @param items    pull requests in this page
 * @param page     one-based page number
 * @param pageSize maximum number of pull requests in a page
 * @param hasNext  whether another page is available
 */
public record PullRequestPage(
        List<PullRequestDto> items,
        int page,
        int pageSize,
        boolean hasNext) {

    /**
     * Makes a defensive copy of the page items.
     */
    public PullRequestPage {
        items = List.copyOf(items);
    }
}
