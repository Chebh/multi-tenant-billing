package com.chebh.billing.dunning.job;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.chebh.billing.dunning.service.DunningService;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.domain.TenantStatus;
import com.chebh.billing.tenant.repository.TenantRepository;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

@Component
public class DunningJob {

	private final TenantRepository tenantRepository;
	private final DunningService dunningService;

	public DunningJob(TenantRepository tenantRepository, DunningService dunningService) {
		this.tenantRepository = tenantRepository;
		this.dunningService = dunningService;
	}

	@Scheduled(cron = "${billing.dunning.cron:0 0 * * * *}")
	@SchedulerLock(name = "subscriptionDunningJob", lockAtMostFor = "PT55M")
	public void processRetries() {
		for (Tenant tenant : tenantRepository.findAllByStatus(TenantStatus.ACTIVE)) {
			try {
				TenantContext.setTenantId(tenant.getId());
				dunningService.processDueRetries();
			} finally {
				TenantContext.clear();
			}
		}
	}
}
