package com.chebh.billing.billing.job;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.chebh.billing.billing.service.TrialEndingReminderService;
import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.domain.TenantStatus;
import com.chebh.billing.tenant.repository.TenantRepository;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

@Component
public class TrialEndingJob {

	private final TenantRepository tenantRepository;
	private final TrialEndingReminderService reminderService;

	public TrialEndingJob(TenantRepository tenantRepository, TrialEndingReminderService reminderService) {
		this.tenantRepository = tenantRepository;
		this.reminderService = reminderService;
	}

	@Scheduled(cron = "${billing.trial-ending.cron:0 0 * * * *}")
	@SchedulerLock(name = "trialEndingReminderJob", lockAtMostFor = "PT55M")
	public void sendTrialEndingReminders() {
		for (Tenant tenant : tenantRepository.findAllByStatus(TenantStatus.ACTIVE)) {
			try {
				TenantContext.setTenantId(tenant.getId());
				reminderService.sendForCurrentTenant();
			} finally {
				TenantContext.clear();
			}
		}
	}

}
