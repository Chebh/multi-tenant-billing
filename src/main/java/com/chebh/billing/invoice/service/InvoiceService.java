package com.chebh.billing.invoice.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.audit.service.AuditLogService;
import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.domain.InvoiceLine;
import com.chebh.billing.invoice.domain.InvoiceType;
import com.chebh.billing.invoice.repository.InvoiceLineRepository;
import com.chebh.billing.invoice.repository.InvoiceRepository;
import com.chebh.billing.invoice.web.dto.InvoiceLineResponse;
import com.chebh.billing.invoice.web.dto.InvoiceResponse;
import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.plan.domain.PricingModel;
import com.chebh.billing.shared.exception.BusinessException;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.exception.ResourceNotFoundException;
import com.chebh.billing.payment.service.IdempotencyService;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.webhook.domain.WebhookEventType;
import com.chebh.billing.webhook.service.WebhookEventPublisher;

@Service
public class InvoiceService {

	private final InvoiceRepository invoiceRepository;
	private final InvoiceLineRepository invoiceLineRepository;
	private final InvoiceNumberService invoiceNumberService;
	private final WebhookEventPublisher webhookEventPublisher;
	private final AuditLogService auditLogService;
	private final IdempotencyService idempotencyService;

	public InvoiceService(InvoiceRepository invoiceRepository, InvoiceLineRepository invoiceLineRepository,
			InvoiceNumberService invoiceNumberService, WebhookEventPublisher webhookEventPublisher,
			AuditLogService auditLogService, IdempotencyService idempotencyService) {
		this.invoiceRepository = invoiceRepository;
		this.invoiceLineRepository = invoiceLineRepository;
		this.invoiceNumberService = invoiceNumberService;
		this.webhookEventPublisher = webhookEventPublisher;
		this.auditLogService = auditLogService;
		this.idempotencyService = idempotencyService;
	}

	@Transactional
	public Invoice createSubscriptionInvoice(Subscription subscription, Plan plan, int quantity) {
		int billedQuantity = switch (plan.getPricingModel()) {
			case FLAT -> 1;
			case PER_SEAT -> quantity;
			case USAGE -> throw new BusinessException(ErrorCode.INVALID_STATE,
					"Usage-based plans require usage metering, which is not enabled");
		};
		BigDecimal recurringSubtotal = plan.getAmountMinor().multiply(BigDecimal.valueOf(billedQuantity));
		BigDecimal deferredProration = subscription.getPendingProrationMinor();
		BigDecimal subtotal = recurringSubtotal.add(deferredProration);
		BigDecimal taxPercentage = subscription.getTaxPercentage();
		BigDecimal tax = calculateTax(subtotal, taxPercentage);
		Invoice invoice = create(subscription.getId(), InvoiceType.SUBSCRIPTION, plan.getCurrency(), subtotal, tax,
				taxPercentage, billedQuantity, plan.getName() + " subscription",
				subscription.getCurrentPeriodStart(), subscription.getCurrentPeriodEnd(), deferredProration);
		if (deferredProration.signum() != 0) {
			subscription.clearPendingProration();
		}
		return invoice;
	}

	@Transactional
	public Invoice createUsageInvoice(Subscription subscription, Plan plan, int quantity,
			OffsetDateTime periodStart, OffsetDateTime periodEnd) {
		BigDecimal subtotal = plan.getAmountMinor().multiply(BigDecimal.valueOf(quantity));
		BigDecimal taxPercentage = subscription.getTaxPercentage();
		BigDecimal tax = calculateTax(subtotal, taxPercentage);
		return create(subscription.getId(), InvoiceType.SUBSCRIPTION, plan.getCurrency(), subtotal, tax,
				taxPercentage, quantity, plan.getName() + " usage", periodStart, periodEnd);
	}

	@Transactional
	public Optional<Invoice> createProrationInvoice(Subscription subscription, Plan plan,
			BigDecimal netMinor, OffsetDateTime periodStart, OffsetDateTime periodEnd) {
		if (netMinor.signum() == 0) {
			return Optional.empty();
		}
		BigDecimal taxPercentage = subscription.getTaxPercentage();
		BigDecimal tax = calculateTax(netMinor, taxPercentage);
		Invoice invoice = create(subscription.getId(), InvoiceType.PRORATION, plan.getCurrency(),
				netMinor, tax, taxPercentage, 1, "Proration for plan change to " + plan.getName(),
				periodStart, periodEnd);
		return Optional.of(invoice);
	}

	@Transactional(readOnly = true)
	public Invoice get(UUID id) {
		return invoiceRepository.findById(id)
				.orElseThrow(() -> new ResourceNotFoundException(ErrorCode.INVOICE_NOT_FOUND, "Invoice not found"));
	}

	@Transactional
	public InvoiceResponse writeOff(UUID invoiceId, String idempotencyKey) {
		String key = idempotencyService.normalizeKey(idempotencyKey);
		if (key == null) {
			throw new BusinessException(ErrorCode.VALIDATION_ERROR,
					"Idempotency-Key is required for this operation");
		}
		String operation = "invoice_write_off";
		var existing = idempotencyService.reserveOrLoad(key, operation, invoiceId.toString());
		if (existing.isPresent()) {
			return idempotencyService.originalResponse(existing.get(), InvoiceResponse.class);
		}

		Invoice invoice = get(invoiceId);
		invoice.writeOff();
		auditLogService.record("invoice.written_off", "invoice", invoiceId);
		InvoiceResponse response = InvoiceResponse.from(invoice, invoiceLineRepository
				.findAllByInvoiceIdOrderByCreatedAtAsc(invoiceId).stream()
				.map(InvoiceLineResponse::from)
				.toList());
		idempotencyService.complete(key, operation, invoiceId, null, response);
		return response;
	}

	@Transactional(readOnly = true)
	public List<Invoice> listForSubscription(UUID subscriptionId) {
		return invoiceRepository.findAllBySubscriptionIdOrderByCreatedAtDesc(subscriptionId);
	}

	@Transactional(readOnly = true)
	public List<InvoiceLine> getLines(UUID invoiceId) {
		return invoiceLineRepository.findAllByInvoiceIdOrderByCreatedAtAsc(invoiceId);
	}

	private Invoice create(UUID subscriptionId, InvoiceType type, String currency, BigDecimal subtotalMinor,
			BigDecimal taxMinor, BigDecimal taxPercentage, int quantity, String description,
			OffsetDateTime periodStart, OffsetDateTime periodEnd) {
		return create(subscriptionId, type, currency, subtotalMinor, taxMinor, taxPercentage,
				quantity, description, periodStart, periodEnd, BigDecimal.ZERO);
	}

	private Invoice create(UUID subscriptionId, InvoiceType type, String currency, BigDecimal subtotalMinor,
			BigDecimal taxMinor, BigDecimal taxPercentage, int quantity, String description,
			OffsetDateTime periodStart, OffsetDateTime periodEnd, BigDecimal deferredProration) {
		OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
		Invoice invoice = new Invoice(subscriptionId, invoiceNumberService.nextNumber(), type, currency,
				subtotalMinor, taxMinor, taxPercentage, subtotalMinor.add(taxMinor),
				now, now.plusDays(30));
		invoice.finalizeInvoice(now);
		Invoice saved = invoiceRepository.saveAndFlush(invoice);
		BigDecimal recurringSubtotal = subtotalMinor.subtract(deferredProration);
		invoiceLineRepository.save(new InvoiceLine(saved.getId(), description, quantity, recurringSubtotal,
				periodStart, periodEnd));
		if (deferredProration.signum() != 0) {
			invoiceLineRepository.save(new InvoiceLine(saved.getId(), "Deferred proration adjustment", 1,
					deferredProration, periodStart, periodEnd));
		}
		webhookEventPublisher.enqueue(WebhookEventType.INVOICE_CREATED,
				"{\"invoice_id\":\"" + saved.getId() + "\",\"total_minor\":" + saved.getTotalMinor() + "}");
		auditLogService.record("invoice.created", "invoice", saved.getId());
		if (saved.getTotalMinor().signum() <= 0) {
			saved.markPaid(now);
			webhookEventPublisher.enqueue(WebhookEventType.INVOICE_PAID,
					"{\"invoice_id\":\"" + saved.getId() + "\"}");
			auditLogService.record("invoice.paid_without_payment", "invoice", saved.getId());
		}
		return saved;
	}

	private BigDecimal calculateTax(BigDecimal amountMinor, BigDecimal percentage) {
		return amountMinor.multiply(percentage)
				.divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
	}

}
