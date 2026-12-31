/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Comment thread states supported by the dashboard and Azure DevOps.
 */
@Getter
@RequiredArgsConstructor
public enum PullRequestCommentStatus {
    /** Thread is active and may receive additional comments. */
    ACTIVE(1),
    /** Thread has been resolved. */
    RESOLVED(2);

    private final int azureStatus;
}
