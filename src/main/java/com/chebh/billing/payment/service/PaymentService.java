package com.chebh.billing.payment.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.domain.InvoiceStatus;
import com.chebh.billing.invoice.repository.InvoiceRepository;
import com.chebh.billing.payment.domain.PaymentAttempt;
import com.chebh.billing.payment.domain.PaymentStatus;
import com.chebh.billing.payment.repository.PaymentAttemptRepository;
import com.chebh.billing.shared.exception.ConflictException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.exception.ResourceNotFoundException;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.subscription.domain.SubscriptionStatus;
import com.chebh.billing.subscription.repository.SubscriptionRepository;

@Service
public class PaymentService {

	private final InvoiceRepository invoiceRepository;
	private final PaymentAttemptRepository attemptRepository;
	private final SubscriptionRepository subscriptionRepository;
	private final PaymentSimulator paymentSimulator;

	public PaymentService(InvoiceRepository invoiceRepository, PaymentAttemptRepository attemptRepository,
			SubscriptionRepository subscriptionRepository, PaymentSimulator paymentSimulator) {
		this.invoiceRepository = invoiceRepository;
		this.attemptRepository = attemptRepository;
		this.subscriptionRepository = subscriptionRepository;
		this.paymentSimulator = paymentSimulator;
	}

	@Transactional
	public PaymentAttempt simulatePayment(UUID invoiceId, boolean succeed) {
		Invoice invoice = invoiceRepository.findById(invoiceId)
				.orElseThrow(() -> new ResourceNotFoundException(ErrorCode.INVOICE_NOT_FOUND, "Invoice not found"));
		if (invoice.getStatus() != InvoiceStatus.OPEN && invoice.getStatus() != InvoiceStatus.PAST_DUE) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"Only open or past-due invoices can be paid");
		}
		if (invoice.getTotalMinor() <= 0) {
			throw new ConflictException(ErrorCode.INVALID_STATE,
					"Zero-value and credit invoices do not require a payment attempt");
		}

		PaymentStatus status = paymentSimulator.simulate(succeed);
		PaymentAttempt attempt = attemptRepository.saveAndFlush(new PaymentAttempt(invoice.getId(),
				invoice.getTotalMinor(), invoice.getCurrency(), status,
				status == PaymentStatus.FAILED ? "Simulated payment failure" : null));
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		if (status == PaymentStatus.SUCCEEDED) {
			invoice.markPaid(now);
			applySuccessfulPayment(invoice);
		} else {
			invoice.markPastDue();
			applyFailedPayment(invoice);
		}
		return attempt;
	}

	@Transactional
	public PaymentAttempt simulateScheduledPayment(UUID invoiceId) {
		return simulatePayment(invoiceId, paymentSimulator.scheduledPaymentSucceeds());
	}

	@Transactional(readOnly = true)
	public List<PaymentAttempt> listAttempts(UUID invoiceId) {
		return attemptRepository.findAllByInvoiceIdOrderByAttemptedAtDesc(invoiceId);
	}

	private void applySuccessfulPayment(Invoice invoice) {
		if (invoice.getSubscriptionId() == null) {
			return;
		}
		subscriptionRepository.findById(invoice.getSubscriptionId())
				.filter(subscription -> subscription.getStatus() != SubscriptionStatus.CANCELED)
				.ifPresent(Subscription::markActive);
	}

	private void applyFailedPayment(Invoice invoice) {
		if (invoice.getSubscriptionId() == null) {
			return;
		}
		subscriptionRepository.findById(invoice.getSubscriptionId())
				.filter(subscription -> subscription.getStatus() != SubscriptionStatus.CANCELED)
				.ifPresent(Subscription::markPastDue);
	}
}
