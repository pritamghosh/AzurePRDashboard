package io.github.pritamghosh.azuredashboard.model;

/** Current authenticated user's identity returned by GET /api/user. */
public record UserDto(String id, String displayName, String imageUrl) {
}
