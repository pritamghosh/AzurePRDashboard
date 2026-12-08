/*
 * Copyright © 2026 Pritam Ghosh.
 *
 * Licensed under the MIT License.
 * See the LICENSE file in the project root for license information.
 */

package io.github.pritamghosh.azuredashboard.model;

/**
 * Azure DevOps identity details exposed by the dashboard API.
 *
 * @param id          Azure DevOps identity ID
 * @param displayName user-facing display name
 * @param email       email address or unique name
 * @param imageUrl    profile image URL, when available
 * @param jobTitle    job title, when available
 * @param active      whether the identity is active
 */
public record IdentityDto(String id, String displayName, String email, String imageUrl, String jobTitle, boolean active) {
}
