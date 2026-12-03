package com.chebh.billing.subscription.domain;

import java.time.OffsetDateTime;
import java.math.BigDecimal;

import org.hibernate.annotations.SQLRestriction;

import com.chebh.billing.shared.domain.BaseEntity;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.util.MoneyUtils;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

@Entity
@Table(name = "subscriptions")
@SQLRestriction("deleted = false")
public class Subscription extends BaseEntity {

	@Convert(converter = SubscriptionStatusConverter.class)
	@Column(nullable = false, length = 32)
	private SubscriptionStatus status;

	@Column(name = "current_period_start", nullable = false)
	private OffsetDateTime currentPeriodStart;

	@Column(name = "current_period_end", nullable = false)
	private OffsetDateTime currentPeriodEnd;

	@Column(name = "trial_ends_at")
	private OffsetDateTime trialEndsAt;

	@Column(name = "trial_reminder_sent_at")
	private OffsetDateTime trialReminderSentAt;

	@Column(name = "pending_proration_minor", nullable = false, precision = 19, scale = 0)
	private BigDecimal pendingProrationMinor = BigDecimal.ZERO;

	@Column(name = "canceled_at")
	private OffsetDateTime canceledAt;

	@Convert(converter = CancellationReasonConverter.class)
	@Column(name = "cancellation_reason")
	private CancellationReason cancellationReason;

	@Column(name = "cancel_at_period_end", nullable = false)
	private boolean cancelAtPeriodEnd;

	@Column(name = "tax_percentage", nullable = false, precision = 5, scale = 2)
	private BigDecimal taxPercentage;

	protected Subscription() {
	}

	public Subscription(SubscriptionStatus status, OffsetDateTime currentPeriodStart,
			OffsetDateTime currentPeriodEnd, OffsetDateTime trialEndsAt, BigDecimal taxPercentage) {
		this.status = status;
		this.currentPeriodStart = currentPeriodStart;
		this.currentPeriodEnd = currentPeriodEnd;
		this.trialEndsAt = trialEndsAt;
		this.taxPercentage = taxPercentage;
	}

	public SubscriptionStatus getStatus() {
		return status;
	}

	public OffsetDateTime getCurrentPeriodStart() {
		return currentPeriodStart;
	}

	public OffsetDateTime getCurrentPeriodEnd() {
		return currentPeriodEnd;
	}

	public OffsetDateTime getTrialEndsAt() {
		return trialEndsAt;
	}

	public OffsetDateTime getTrialReminderSentAt() {
		return trialReminderSentAt;
	}

	public BigDecimal getPendingProrationMinor() {
		return pendingProrationMinor;
	}

	public OffsetDateTime getCanceledAt() {
		return canceledAt;
	}

	public CancellationReason getCancellationReason() {
		return cancellationReason;
	}

	public boolean isCancelAtPeriodEnd() {
		return cancelAtPeriodEnd;
	}

	public BigDecimal getTaxPercentage() {
		return taxPercentage;
	}

	public void cancelImmediately(OffsetDateTime at, CancellationReason reason) {
		status = SubscriptionStatus.CANCELED;
		cancelAtPeriodEnd = false;
		canceledAt = at;
		cancellationReason = reason;
	}

	public void cancelAtPeriodEnd(CancellationReason reason) {
		cancelAtPeriodEnd = true;
		cancellationReason = reason;
	}

	public void reactivate(OffsetDateTime at) {
		status = trialEndsAt != null && trialEndsAt.isAfter(at)
				? SubscriptionStatus.TRIALING
				: SubscriptionStatus.ACTIVE;
		cancelAtPeriodEnd = false;
		canceledAt = null;
		cancellationReason = null;
	}

	public void markPastDue() {
		status = SubscriptionStatus.PAST_DUE;
	}

	public void markUnpaid() {
		status = SubscriptionStatus.UNPAID;
	}

	public void markTrialReminderSent(OffsetDateTime at) {
		trialReminderSentAt = at;
	}

	public void addPendingProration(BigDecimal amountMinor) {
		pendingProrationMinor = MoneyUtils.minorUnits(pendingProrationMinor.add(amountMinor));
	}

	public void clearPendingProration() {
		pendingProrationMinor = BigDecimal.ZERO;
	}

	public void markActive() {
		if (status != SubscriptionStatus.CANCELED) {
			status = SubscriptionStatus.ACTIVE;
		}
	}

	public void pause() {
		if (status != SubscriptionStatus.ACTIVE && status != SubscriptionStatus.TRIALING) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"Only active or trialing subscriptions can be paused");
		}
		status = SubscriptionStatus.PAUSED;
	}

	public void resume(OffsetDateTime at) {
		if (status != SubscriptionStatus.PAUSED) {
			throw new ConflictException(ErrorCode.INVALID_STATE, "Only paused subscriptions can be resumed");
		}
		status = trialEndsAt != null && trialEndsAt.isAfter(at)
				? SubscriptionStatus.TRIALING
				: SubscriptionStatus.ACTIVE;
	}

	public void renew(OffsetDateTime periodStart, OffsetDateTime periodEnd) {
		status = SubscriptionStatus.ACTIVE;
		currentPeriodStart = periodStart;
		currentPeriodEnd = periodEnd;
		trialEndsAt = null;
	}
}
