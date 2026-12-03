package com.chebh.billing.tenant.service;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.exception.ResourceNotFoundException;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.domain.TenantStatus;
import com.chebh.billing.tenant.repository.TenantRepository;
import com.chebh.billing.tenant.web.dto.TenantCreateRequest;
import com.chebh.billing.tenant.web.dto.TenantResponse;
import com.chebh.billing.tenant.web.dto.TenantStatusUpdateRequest;
import com.chebh.billing.tenant.web.dto.TenantUpdateRequest;

@Service
public class TenantService {

	private final TenantRepository tenantRepository;
	private final AuditLogService auditLogService;
	private final TenantProvisioningIdempotencyService provisioningIdempotencyService;

	public TenantService(TenantRepository tenantRepository, AuditLogService auditLogService,
			TenantProvisioningIdempotencyService provisioningIdempotencyService) {
		this.tenantRepository = tenantRepository;
		this.auditLogService = auditLogService;
		this.provisioningIdempotencyService = provisioningIdempotencyService;
	}

	@Transactional
	public Tenant create(TenantCreateRequest request) {
		return createTenant(request);
	}

	@Transactional
	public TenantResponse create(TenantCreateRequest request, String idempotencyKey, String actor) {
		if (idempotencyKey == null) {
			return TenantResponse.from(createTenant(request));
		}
		var existing = provisioningIdempotencyService.reserveOrLoad(
				idempotencyKey, actor, requestFingerprint(request));
		if (existing.isPresent()) {
			return provisioningIdempotencyService.originalResponse(existing.get(), TenantResponse.class);
		}
		Tenant tenant = createTenant(request);
		TenantResponse response = TenantResponse.from(tenant);
		provisioningIdempotencyService.complete(idempotencyKey, actor, tenant.getId(), response);
		return response;
	}

	private Tenant createTenant(TenantCreateRequest request) {
		validateTimezone(request.timezone());
		if (tenantRepository.existsBySlug(request.slug())) {
			throw new ConflictException(ErrorCode.TENANT_SLUG_CONFLICT,
					"A tenant with this slug already exists");
		}
		Tenant tenant;
		try {
			tenant = tenantRepository.saveAndFlush(
					new Tenant(request.name(), request.slug(), request.timezone(), request.currency()));
		} catch (DataIntegrityViolationException exception) {
			throw new ConflictException(ErrorCode.TENANT_SLUG_CONFLICT,
					"A tenant with this slug already exists");
		}
		auditLogService.recordForTenant(tenant.getId(), "tenant.created", "tenant", tenant.getId());
		return tenant;
	}

	private String requestFingerprint(TenantCreateRequest request) {
		return field(request.name()) + field(request.slug()) + field(request.timezone()) + field(request.currency());
	}

	private String field(String value) {
		return value == null ? "-1:" : value.length() + ":" + value;
	}

	@Transactional(readOnly = true)
	public Tenant getCurrent() {
		return requireTenant(TenantContext.requireTenantId());
	}

	@Transactional
	public Tenant updateCurrent(TenantUpdateRequest request) {
		UUID tenantId = TenantContext.requireTenantId();
		validateTimezone(request.timezone());
		Tenant tenant = requireTenant(tenantId);
		tenantRepository.findBySlug(request.slug())
				.filter(existing -> !existing.getId().equals(tenantId))
				.ifPresent(existing -> {
					throw new ConflictException(ErrorCode.TENANT_SLUG_CONFLICT,
							"A tenant with this slug already exists");
				});
		tenant.update(request.name(), request.slug(), request.timezone(), request.currency());
		auditLogService.record("tenant.updated", "tenant", tenant.getId());
		return tenant;
	}

	@Transactional
	public Tenant updateStatus(TenantStatusUpdateRequest request) {
		Tenant tenant = requireTenant(TenantContext.requireTenantId());
		tenant.setStatus(request.status());
		auditLogService.record("tenant.status_changed", "tenant", tenant.getId());
		return tenant;
	}

	@Transactional(readOnly = true)
	public Tenant requireActive(UUID tenantId) {
		Tenant tenant = requireTenant(tenantId);
		if (tenant.getStatus() != TenantStatus.ACTIVE) {
			throw new ConflictException(ErrorCode.TENANT_INACTIVE,
					"Tenant must be active to manage billing resources");
		}
		return tenant;
	}

	private Tenant requireTenant(UUID tenantId) {
		return tenantRepository.findById(tenantId)
				.orElseThrow(() -> new ResourceNotFoundException(ErrorCode.TENANT_NOT_FOUND, "Tenant not found"));
	}

	private void validateTimezone(String timezone) {
		try {
			ZoneId.of(timezone);
		} catch (DateTimeException exception) {
			throw new com.chebh.billing.shared.exception.BusinessException(
					ErrorCode.VALIDATION_ERROR, "Unknown timezone: " + timezone);
		}
	}
}
