package io.github.pritamghosh.azuredashboard.model;

public record IdentityDto(String id, String displayName, String email, String imageUrl, String jobTitle, boolean active) {
}
