package com.chebh.billing.webhook.job;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.chebh.billing.shared.security.TenantContext;
import com.chebh.billing.tenant.domain.Tenant;
import com.chebh.billing.tenant.domain.TenantStatus;
import com.chebh.billing.tenant.repository.TenantRepository;
import com.chebh.billing.webhook.service.WebhookDeliveryService;
import com.chebh.billing.webhook.service.OutboxDispatcher;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;

@Component
public class WebhookRetryJob {

	private final TenantRepository tenantRepository;
	private final WebhookDeliveryService deliveryService;
	private final OutboxDispatcher outboxDispatcher;

	public WebhookRetryJob(TenantRepository tenantRepository, WebhookDeliveryService deliveryService,
			OutboxDispatcher outboxDispatcher) {
		this.tenantRepository = tenantRepository;
		this.deliveryService = deliveryService;
		this.outboxDispatcher = outboxDispatcher;
	}

	@Scheduled(cron = "${billing.webhook.retry-cron:0 */5 * * * *}")
	@SchedulerLock(name = "webhookRetryJob", lockAtMostFor = "PT4M")
	public void retryDueDeliveries() {
		for (Tenant tenant : tenantRepository.findAllByStatus(TenantStatus.ACTIVE)) {
			try {
				TenantContext.setTenantId(tenant.getId());
				outboxDispatcher.dispatchPending();
				deliveryService.dispatchDue();
			} finally {
				TenantContext.clear();
			}
		}
	}
}
