package com.chebh.billing.tenant.web;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.chebh.billing.tenant.service.TenantService;
import com.chebh.billing.tenant.web.dto.TenantCreateRequest;
import com.chebh.billing.tenant.web.dto.TenantResponse;
import com.chebh.billing.tenant.web.dto.TenantStatusUpdateRequest;
import com.chebh.billing.tenant.web.dto.TenantUpdateRequest;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/tenants")
public class TenantController {

	private final TenantService tenantService;

	public TenantController(TenantService tenantService) {
		this.tenantService = tenantService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public TenantResponse create(
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
			@AuthenticationPrincipal Jwt jwt,
			@Valid @RequestBody TenantCreateRequest request) {
		return TenantResponse.from(tenantService.create(request, idempotencyKey, jwt.getSubject()));
	}

	@GetMapping("/me")
	public TenantResponse getCurrent() {
		return TenantResponse.from(tenantService.getCurrent());
	}

	@PutMapping("/me")
	public TenantResponse updateCurrent(@Valid @RequestBody TenantUpdateRequest request) {
		return TenantResponse.from(tenantService.updateCurrent(request));
	}

	@PatchMapping("/me/status")
	public TenantResponse updateStatus(@Valid @RequestBody TenantStatusUpdateRequest request) {
		return TenantResponse.from(tenantService.updateStatus(request));
	}
}
