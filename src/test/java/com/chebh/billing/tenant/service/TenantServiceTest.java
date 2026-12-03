package com.chebh.billing.tenant.service;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.repository.TenantRepository;
import com.chebh.billing.tenant.web.dto.TenantCreateRequest;
import com.chebh.billing.tenant.web.dto.TenantResponse;

class TenantServiceTest {

	private final TenantRepository tenantRepository = mock(TenantRepository.class);
	private final AuditLogService auditLogService = mock(AuditLogService.class);
	private final TenantProvisioningIdempotencyService idempotencyService =
			mock(TenantProvisioningIdempotencyService.class);
	private final TenantService service = new TenantService(
			tenantRepository, auditLogService, idempotencyService);

	@Test
	void repeatedProvisioningReturnsTheOriginalTenant() {
		UUID tenantId = UUID.randomUUID();
		TenantResponse existingTenant = mock(TenantResponse.class);
		var reservation = new TenantProvisioningIdempotencyService.Reservation(tenantId, "snapshot");
		TenantCreateRequest request = new TenantCreateRequest("Alpha", "alpha", "UTC", "USD");
		when(idempotencyService.reserveOrLoad("tenant-once", "admin-sub", "5:Alpha5:alpha3:UTC3:USD"))
				.thenReturn(Optional.of(reservation));
		when(idempotencyService.originalResponse(reservation, TenantResponse.class)).thenReturn(existingTenant);

		TenantResponse result = service.create(request, "tenant-once", "admin-sub");

		assertSame(existingTenant, result);
		verify(tenantRepository, never()).saveAndFlush(org.mockito.ArgumentMatchers.any(Tenant.class));
		verify(auditLogService, never()).recordForTenant(
				org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
				org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
		verify(idempotencyService, never()).complete(
				org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
				org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
	}
}
