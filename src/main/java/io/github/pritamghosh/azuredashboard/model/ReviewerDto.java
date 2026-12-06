/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

/**
 * Lightweight reviewer summary sent to the frontend with each pull request.
 * vote values: Approved | ApprovedWithSuggestions | WaitingForAuthor | Rejected | NoVote
 *
 * @param displayName reviewer's display name
 * @param vote Human-readable vote string mapped from the Azure DevOps integer vote
 * @param required whether the reviewer must approve the pull request
 * @param hasDeclined whether the reviewer has declined the review
 */
public record ReviewerDto(String displayName, String vote, boolean required, boolean hasDeclined) {
}
