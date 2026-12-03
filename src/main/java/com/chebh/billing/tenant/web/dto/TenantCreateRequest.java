package com.chebh.billing.tenant.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record TenantCreateRequest(
		@NotBlank @Size(max = 255) String name,
		@NotBlank @Size(max = 100) @Pattern(regexp = "[a-z0-9]+(?:-[a-z0-9]+)*") String slug,
		@NotBlank @Size(max = 100) String timezone,
		@NotBlank @Pattern(regexp = "[A-Z]{3}") String currency) {
}
