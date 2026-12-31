/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

/**
 * Current authenticated user's identity returned by {@code GET /api/user}.
 *
 * @param id          Azure DevOps identity ID
 * @param displayName user-facing display name
 * @param imageUrl    profile image URL
 */
public record UserDto(String id, String displayName, String imageUrl) {
}
