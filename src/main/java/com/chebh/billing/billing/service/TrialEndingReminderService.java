package com.chebh.billing.billing.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.repository.SubscriptionRepository;
import com.chebh.billing.webhook.domain.WebhookEventType;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

@Service
public class TrialEndingReminderService {

	private final SubscriptionRepository subscriptionRepository;
	private final WebhookEventPublisher webhookEventPublisher;

	public TrialEndingReminderService(SubscriptionRepository subscriptionRepository,
			WebhookEventPublisher webhookEventPublisher) {
		this.subscriptionRepository = subscriptionRepository;
		this.webhookEventPublisher = webhookEventPublisher;
	}

	@Transactional
	public void sendForCurrentTenant() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		for (Subscription subscription : subscriptionRepository
				.findAllByStatusAndTrialEndsAtBetweenAndTrialReminderSentAtIsNull(
						SubscriptionStatus.TRIALING, now, now.plusDays(3))) {
			webhookEventPublisher.enqueue(WebhookEventType.SUBSCRIPTION_TRIAL_WILL_END,
					"{\"subscription_id\":\"" + subscription.getId() + "\",\"trial_ends_at\":\""
							+ subscription.getTrialEndsAt() + "\"}");
			subscription.markTrialReminderSent(now);
		}
	}
}
