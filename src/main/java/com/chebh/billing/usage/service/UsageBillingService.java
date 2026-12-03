package com.chebh.billing.usage.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.service.InvoiceService;
import com.chebh.billing.plan.domain.Plan;
import com.chebh.billing.subscription.domain.Subscription;
import com.chebh.billing.usage.domain.UsageRecord;
import com.chebh.billing.usage.repository.UsageRecordRepository;

@Service
public class UsageBillingService {

	private final UsageRecordRepository usageRecordRepository;
	private final InvoiceService invoiceService;

	public UsageBillingService(UsageRecordRepository usageRecordRepository, InvoiceService invoiceService) {
		this.usageRecordRepository = usageRecordRepository;
		this.invoiceService = invoiceService;
	}

	@Transactional
	public Optional<Invoice> invoicePeriod(Subscription subscription, Plan plan,
			OffsetDateTime periodStart, OffsetDateTime periodEnd) {
		List<UsageRecord> records = usageRecordRepository
				.findAllBySubscriptionIdAndInvoiceIdIsNullAndOccurredAtGreaterThanEqualAndOccurredAtLessThanOrderByOccurredAtAsc(
						subscription.getId(), periodStart, periodEnd);
		if (records.isEmpty()) {
			return Optional.empty();
		}

		int quantity = records.stream().mapToInt(UsageRecord::getQuantity).reduce(0, Math::addExact);
		Invoice invoice = invoiceService.createUsageInvoice(
				subscription, plan, quantity, periodStart, periodEnd);
		records.forEach(record -> record.assignToInvoice(invoice.getId()));
		usageRecordRepository.saveAll(records);
		return Optional.of(invoice);
	}
}
