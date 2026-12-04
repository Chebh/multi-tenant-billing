package com.chebh.billing.billing.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.domain.InvoiceStatus;
import com.chebh.billing.invoice.service.InvoiceService;
import com.chebh.billing.payment.service.PaymentService;
import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.domain.PlanInterval;
import com.chebh.billing.plan.repository.PlanRepository;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.exception.ResourceNotFoundException;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionItem;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.repository.SubscriptionItemRepository;
import com.chebh.billing.subscription.repository.SubscriptionRepository;
import com.chebh.billing.usage.service.UsageBillingService;
import com.chebh.billing.plan.domain.PricingModel;

@Service
public class RenewalService {

	private final SubscriptionRepository subscriptionRepository;
	private final SubscriptionItemRepository itemRepository;
	private final PlanRepository planRepository;
	private final InvoiceService invoiceService;
	private final PaymentService paymentService;
	private final UsageBillingService usageBillingService;
	private final Timer renewalLag;

	public RenewalService(SubscriptionRepository subscriptionRepository,
			SubscriptionItemRepository itemRepository,
			PlanRepository planRepository,
			InvoiceService invoiceService,
			PaymentService paymentService,
			UsageBillingService usageBillingService,
			MeterRegistry meterRegistry) {
		this.subscriptionRepository = subscriptionRepository;
		this.itemRepository = itemRepository;
		this.planRepository = planRepository;
		this.invoiceService = invoiceService;
		this.paymentService = paymentService;
		this.usageBillingService = usageBillingService;
		this.renewalLag = Timer.builder("billing.renewal.lag")
				.description("Time between a subscription renewal becoming due and processing")
				.publishPercentileHistogram()
				.register(meterRegistry);
	}

	@Transactional
	public int processDueRenewals() {
		return processDueRenewals(OffsetDateTime.now(ZoneOffset.UTC));
	}

	int processDueRenewals(OffsetDateTime now) {
		List<Subscription> due = new ArrayList<>();
		due.addAll(subscriptionRepository.findAllByStatusAndCurrentPeriodEndLessThanEqual(
				SubscriptionStatus.ACTIVE, now));
		due.addAll(subscriptionRepository.findAllByStatusAndCurrentPeriodEndLessThanEqual(
				SubscriptionStatus.TRIALING, now));

		int processed = 0;
		for (Subscription subscription : due) {
			processed += renew(subscription, now);
		}
		return processed;
	}

	private int renew(Subscription subscription, OffsetDateTime now) {
		if (subscription.getCurrentPeriodEnd() != null) {
			Duration lag = Duration.between(subscription.getCurrentPeriodEnd(), now);
			if (!lag.isNegative()) {
				renewalLag.record(lag);
			}
		}
		if (subscription.isCancelAtPeriodEnd()) {
			subscription.cancelImmediately(now, subscription.getCancellationReason());
			return 1;
		}

		SubscriptionItem item = itemRepository.findBySubscriptionId(subscription.getId())
				.orElseThrow(() -> new ResourceNotFoundException(
						ErrorCode.SUBSCRIPTION_NOT_FOUND, "Subscription item not found"));
		Plan plan = planRepository.findById(item.getPlanId())
				.orElseThrow(() -> new ResourceNotFoundException(ErrorCode.PLAN_NOT_FOUND, "Plan not found"));

		int processed = 0;
		while (subscription.getCurrentPeriodEnd() != null
				&& !subscription.getCurrentPeriodEnd().isAfter(now)
				&& subscription.getStatus() != SubscriptionStatus.CANCELED
				&& subscription.getStatus() != SubscriptionStatus.PAST_DUE) {
			OffsetDateTime billedPeriodStart = subscription.getCurrentPeriodStart();
			OffsetDateTime periodStart = subscription.getCurrentPeriodEnd();
			OffsetDateTime periodEnd = nextPeriod(periodStart, plan.getBillingInterval());
			subscription.renew(periodStart, periodEnd);
			if (plan.getPricingModel() == PricingModel.USAGE) {
				usageBillingService.invoicePeriod(subscription, plan, billedPeriodStart, periodStart)
						.filter(invoice -> invoice.getStatus() == InvoiceStatus.OPEN)
						.ifPresent(invoice -> paymentService.simulateScheduledPayment(invoice.getId()));
			} else {
				Invoice invoice = invoiceService.createSubscriptionInvoice(subscription, plan, item.getQuantity());
				if (invoice.getStatus() == InvoiceStatus.OPEN) {
					paymentService.simulateScheduledPayment(invoice.getId());
				}
			}
			processed++;
			if (subscription.getStatus() == SubscriptionStatus.PAST_DUE) {
				break;
			}
		}
		return processed;
	}

	private OffsetDateTime nextPeriod(OffsetDateTime from, PlanInterval interval) {
		return switch (interval) {
			case MONTHLY -> from.plusMonths(1);
			case YEARLY -> from.plusYears(1);
		};
	}
}
