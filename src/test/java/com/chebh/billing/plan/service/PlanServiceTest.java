package com.chebh.billing.plan.service;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.payment.service.IdempotencyService;
import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.domain.PlanInterval;
import com.chebh.billing.plan.domain.PricingModel;
import com.chebh.billing.plan.repository.PlanRepository;
import com.chebh.billing.plan.web.dto.PlanRequest;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.tenant.service.TenantService;

class PlanServiceTest {

	private final PlanRepository planRepository = mock(PlanRepository.class);
	private final TenantService tenantService = mock(TenantService.class);
	private final IdempotencyService idempotencyService = mock(IdempotencyService.class);
	private final AuditLogService auditLogService = mock(AuditLogService.class);
	private final PlanService service = new PlanService(
			planRepository, tenantService, idempotencyService, auditLogService);

	@AfterEach
	void clearTenantContext() {
		TenantContext.clear();
	}

	@Test
	void repeatedPlanCreationReturnsTheOriginalPlan() {
		UUID tenantId = UUID.randomUUID();
		UUID planId = UUID.randomUUID();
		PlanRequest request = new PlanRequest("Starter", "STARTER", null,
				PricingModel.FLAT, PlanInterval.MONTHLY, 5000, "USD", 14);
		Plan existingPlan = mock(Plan.class);
		TenantContext.setTenantId(tenantId);
		when(idempotencyService.normalizeKey("plan-once")).thenReturn("plan-once");
		when(idempotencyService.reserveOrLoad("plan-once", "plan_create",
				"7:Starter7:STARTER-1:4:FLAT7:MONTHLY4:50003:USD2:14"))
				.thenReturn(Optional.of(new IdempotencyService.Reservation(planId, null)));
		when(planRepository.findById(planId)).thenReturn(Optional.of(existingPlan));

		Plan result = service.create(request, "plan-once");

		assertSame(existingPlan, result);
		verify(planRepository, never()).saveAndFlush(any(Plan.class));
	}

	@Test
	void createsUsagePlansForMeteredSubscriptions() {
		TenantContext.setTenantId(UUID.randomUUID());
		PlanRequest request = new PlanRequest("Usage", "USAGE", null,
				PricingModel.USAGE, PlanInterval.MONTHLY, 100, "USD", 0);
		when(planRepository.saveAndFlush(any(Plan.class)))
				.thenAnswer(invocation -> invocation.getArgument(0));

		assertNotNull(service.create(request));

		verify(planRepository).saveAndFlush(any(Plan.class));
	}
}
