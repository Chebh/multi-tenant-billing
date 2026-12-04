package com.chebh.billing.billing.job;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.chebh.billing.billing.service.RenewalService;
import com.chebh.billing.shared.observability.BillingAlertService;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.domain.TenantStatus;
import com.chebh.billing.tenant.repository.TenantRepository;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

@Component
public class RenewalJob {

	private final TenantRepository tenantRepository;
	private final RenewalService renewalService;
	private final BillingAlertService billingAlertService;

	public RenewalJob(TenantRepository tenantRepository, RenewalService renewalService,
			BillingAlertService billingAlertService) {
		this.tenantRepository = tenantRepository;
		this.renewalService = renewalService;
		this.billingAlertService = billingAlertService;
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
		billingAlertService.renewalJobCompleted();
	}
}
