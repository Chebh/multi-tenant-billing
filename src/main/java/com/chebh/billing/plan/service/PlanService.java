package com.chebh.billing.plan.service;

import java.util.List;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.repository.PlanRepository;
import com.chebh.billing.plan.web.dto.PlanRequest;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.exception.ResourceNotFoundException;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.tenant.service.TenantService;

@Service
public class PlanService {

	private final PlanRepository planRepository;
	private final TenantService tenantService;

	public PlanService(PlanRepository planRepository, TenantService tenantService) {
		this.planRepository = planRepository;
		this.tenantService = tenantService;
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
		if (planRepository.existsByCode(request.code())) {
			throw new ConflictException(ErrorCode.PLAN_CODE_CONFLICT, "A plan with this code already exists");
		}
		Plan plan = new Plan(request.name(), request.code(), request.description(), request.pricingModel(),
				request.billingInterval(), request.amountMinor(), request.currency(), request.trialDays());
		try {
			return planRepository.saveAndFlush(plan);
		} catch (DataIntegrityViolationException exception) {
			throw new ConflictException(ErrorCode.PLAN_CODE_CONFLICT, "A plan with this code already exists");
		}
	}

	@Transactional
	public Plan update(UUID id, PlanRequest request) {
		tenantService.requireActive(TenantContext.requireTenantId());
		Plan plan = requirePlan(id);
		if (!plan.getCode().equals(request.code()) && planRepository.existsByCode(request.code())) {
			throw new ConflictException(ErrorCode.PLAN_CODE_CONFLICT, "A plan with this code already exists");
		}
		request.applyTo(plan);
		try {
			return planRepository.saveAndFlush(plan);
		} catch (DataIntegrityViolationException exception) {
			throw new ConflictException(ErrorCode.PLAN_CODE_CONFLICT, "A plan with this code already exists");
		}
	}

	@Transactional
	public Plan setActive(UUID id, boolean active) {
		tenantService.requireActive(TenantContext.requireTenantId());
		Plan plan = requirePlan(id);
		plan.setActive(active);
		return plan;
	}

	private Plan requirePlan(UUID id) {
		return planRepository.findById(id)
				.orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PLAN_NOT_FOUND, "Plan not found"));
	}
}
