package com.chebh.billing.plan.service;

import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.domain.PricingModel;
import com.chebh.billing.plan.repository.PlanRepository;
import com.chebh.billing.plan.web.dto.PlanRequest;
import com.chebh.billing.payment.service.IdempotencyService;
import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.exception.ResourceNotFoundException;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.tenant.service.TenantService;

@Service
public class PlanService {

	private final PlanRepository planRepository;
	private final TenantService tenantService;
	private final IdempotencyService idempotencyService;
	private final AuditLogService auditLogService;

	public PlanService(PlanRepository planRepository, TenantService tenantService,
			IdempotencyService idempotencyService, AuditLogService auditLogService) {
		this.planRepository = planRepository;
		this.tenantService = tenantService;
		this.idempotencyService = idempotencyService;
		this.auditLogService = auditLogService;
	}

	@Transactional(readOnly = true)
	public List<Plan> list() {
		tenantService.requireActive(TenantContext.requireTenantId());
		return planRepository.findAllByOrderByNameAsc();
	}

	@Transactional(readOnly = true)
	public Plan get(UUID id) {
		tenantService.requireActive(TenantContext.requireTenantId());
		return requirePlan(id);
	}

	@Transactional
	public Plan create(PlanRequest request) {
		tenantService.requireActive(TenantContext.requireTenantId());
		requireSupportedPricingModel(request);
		if (planRepository.existsByCode(request.code())) {
			throw new ConflictException(ErrorCode.PLAN_CODE_CONFLICT, "A plan with this code already exists");
		}
		Plan plan = new Plan(request.name(), request.code(), request.description(), request.pricingModel(),
				request.billingInterval(), request.amountMinor(), request.currency(), request.trialDays());
		try {
			Plan saved = planRepository.saveAndFlush(plan);
			auditLogService.record("plan.created", "plan", saved.getId());
			return saved;
		} catch (DataIntegrityViolationException exception) {
			throw new ConflictException(ErrorCode.PLAN_CODE_CONFLICT, "A plan with this code already exists");
		}
	}

	@Transactional
	public Plan create(PlanRequest request, String idempotencyKey) {
		if (idempotencyKey == null || idempotencyKey.isBlank()) {
			return create(request);
		}
		String key = idempotencyKey.trim();
		if (key.length() > 255) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"Idempotency-Key must be 255 characters or fewer");
		}
		String operation = "plan_create";
		var existing = idempotencyService.reserveOrLoad(key, operation, requestFingerprint(request));
		if (existing.isPresent()) {
			tenantService.requireActive(TenantContext.requireTenantId());
			return requirePlan(existing.get().resourceId());
		}
		Plan plan = create(request);
		idempotencyService.complete(key, operation, plan.getId());
		return plan;
	}

	@Transactional
	public Plan update(UUID id, PlanRequest request) {
		tenantService.requireActive(TenantContext.requireTenantId());
		requireSupportedPricingModel(request);
		Plan plan = requirePlan(id);
		if (!plan.getCode().equals(request.code()) && planRepository.existsByCode(request.code())) {
			throw new ConflictException(ErrorCode.PLAN_CODE_CONFLICT, "A plan with this code already exists");
		}
		request.applyTo(plan);
		try {
			Plan saved = planRepository.saveAndFlush(plan);
			auditLogService.record("plan.updated", "plan", saved.getId());
			return saved;
		} catch (DataIntegrityViolationException exception) {
			throw new ConflictException(ErrorCode.PLAN_CODE_CONFLICT, "A plan with this code already exists");
		}
	}

	@Transactional
	public Plan setActive(UUID id, boolean active) {
		tenantService.requireActive(TenantContext.requireTenantId());
		Plan plan = requirePlan(id);
		plan.setActive(active);
		auditLogService.record(active ? "plan.activated" : "plan.archived", "plan", plan.getId());
		return plan;
	}

	private Plan requirePlan(UUID id) {
		return planRepository.findById(id)
				.orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PLAN_NOT_FOUND, "Plan not found"));
	}

	private String requestFingerprint(PlanRequest request) {
		return field(request.name()) + field(request.code()) + field(request.description())
				+ field(request.pricingModel().name()) + field(request.billingInterval().name())
				+ field(Long.toString(request.amountMinor())) + field(request.currency())
				+ field(Integer.toString(request.trialDays()));
	}

	private String field(String value) {
		return value == null ? "-1:" : value.length() + ":" + value;
	}

	private void requireSupportedPricingModel(PlanRequest request) {
		if (request.pricingModel() == PricingModel.USAGE) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"Usage-based plans are not available until usage metering is enabled");
		}
	}
}
