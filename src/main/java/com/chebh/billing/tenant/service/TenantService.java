package com.chebh.billing.tenant.service;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.exception.ResourceNotFoundException;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.domain.TenantStatus;
import com.chebh.billing.tenant.repository.TenantRepository;
import com.chebh.billing.tenant.web.dto.TenantCreateRequest;
import com.chebh.billing.tenant.web.dto.TenantStatusUpdateRequest;
import com.chebh.billing.tenant.web.dto.TenantUpdateRequest;

@Service
public class TenantService {

	private final TenantRepository tenantRepository;

	public TenantService(TenantRepository tenantRepository) {
		this.tenantRepository = tenantRepository;
	}

	@Transactional
	public Tenant create(TenantCreateRequest request) {
		validateTimezone(request.timezone());
		if (tenantRepository.existsBySlug(request.slug())) {
			throw new ConflictException(ErrorCode.TENANT_SLUG_CONFLICT,
					"A tenant with this slug already exists");
		}
		try {
			return tenantRepository.saveAndFlush(
					new Tenant(request.name(), request.slug(), request.timezone(), request.currency()));
		} catch (DataIntegrityViolationException exception) {
			throw new ConflictException(ErrorCode.TENANT_SLUG_CONFLICT,
					"A tenant with this slug already exists");
		}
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
		return tenant;
	}

	@Transactional
	public Tenant updateStatus(TenantStatusUpdateRequest request) {
		Tenant tenant = requireTenant(TenantContext.requireTenantId());
		tenant.setStatus(request.status());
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
