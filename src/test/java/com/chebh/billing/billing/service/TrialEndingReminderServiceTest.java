package com.chebh.billing.billing.service;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.repository.SubscriptionRepository;
import com.chebh.billing.webhook.domain.WebhookEventType;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

class TrialEndingReminderServiceTest {

	private final SubscriptionRepository subscriptionRepository = mock(SubscriptionRepository.class);
	private final WebhookEventPublisher webhookEventPublisher = mock(WebhookEventPublisher.class);
	private final TrialEndingReminderService service = new TrialEndingReminderService(
			subscriptionRepository, webhookEventPublisher);

	@Test
	void marksTrialReminderSentAfterEnqueueingTheEvent() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		Subscription subscription = new Subscription(
				SubscriptionStatus.TRIALING, now, now.plusDays(2), now.plusDays(2), BigDecimal.ZERO);
		when(subscriptionRepository.findAllByStatusAndTrialEndsAtBetweenAndTrialReminderSentAtIsNull(
				eq(SubscriptionStatus.TRIALING), any(OffsetDateTime.class), any(OffsetDateTime.class)))
				.thenReturn(List.of(subscription));

		service.sendForCurrentTenant();

		assertNotNull(subscription.getTrialReminderSentAt());
		verify(webhookEventPublisher).enqueue(eq(WebhookEventType.SUBSCRIPTION_TRIAL_WILL_END), any(String.class));
	}
}
