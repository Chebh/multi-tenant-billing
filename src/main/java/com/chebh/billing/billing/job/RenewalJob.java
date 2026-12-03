package com.chebh.billing.billing.job;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.chebh.billing.billing.service.RenewalService;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.domain.TenantStatus;
import com.chebh.billing.tenant.repository.TenantRepository;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

@Component
public class RenewalJob {

	private final TenantRepository tenantRepository;
	private final RenewalService renewalService;

	public RenewalJob(TenantRepository tenantRepository, RenewalService renewalService) {
		this.tenantRepository = tenantRepository;
		this.renewalService = renewalService;
	}

	@Scheduled(cron = "${billing.renewal.cron:0 */15 * * * *}")
	@SchedulerLock(name = "subscriptionRenewalJob", lockAtMostFor = "PT14M")
	public void processRenewals() {
		for (Tenant tenant : tenantRepository.findAllByStatus(TenantStatus.ACTIVE)) {
			try {
				TenantContext.setTenantId(tenant.getId());
				renewalService.processDueRenewals();
			} finally {
				TenantContext.clear();
			}
		}
	}
}
