package com.chebh.billing.subscription.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import com.chebh.billing.shared.exception.ConflictException;

class SubscriptionTest {

	@Test
	void pausesAndResumesActiveSubscription() {
		OffsetDateTime now = OffsetDateTime.of(2026, 2, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		Subscription subscription = new Subscription(
				SubscriptionStatus.ACTIVE, now, now.plusMonths(1), null, BigDecimal.ZERO);

		subscription.pause();
		assertEquals(SubscriptionStatus.PAUSED, subscription.getStatus());

		subscription.resume(now);
		assertEquals(SubscriptionStatus.ACTIVE, subscription.getStatus());
	}

	@Test
	void resumesTrialingSubscriptionAsTrialingWhileTrialRemains() {
		OffsetDateTime now = OffsetDateTime.of(2026, 2, 1, 0, 0, 0, 0, ZoneOffset.UTC);
		Subscription subscription = new Subscription(
				SubscriptionStatus.TRIALING, now, now.plusMonths(1), now.plusDays(3), BigDecimal.ZERO);

		subscription.pause();
		subscription.resume(now);

		assertEquals(SubscriptionStatus.TRIALING, subscription.getStatus());
	}

	@Test
	void rejectsPauseForPastDueSubscription() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		Subscription subscription = new Subscription(
				SubscriptionStatus.PAST_DUE, now, now.plusMonths(1), null, BigDecimal.ZERO);

		assertThrows(ConflictException.class, subscription::pause);
	}

	@Test
	void rejectsResumeForSubscriptionThatIsNotPaused() {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		Subscription subscription = new Subscription(
				SubscriptionStatus.ACTIVE, now, now.plusMonths(1), null, BigDecimal.ZERO);

		assertThrows(ConflictException.class, () -> subscription.resume(now));
	}
}
