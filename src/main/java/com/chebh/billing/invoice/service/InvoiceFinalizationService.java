package com.chebh.billing.invoice.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.repository.InvoiceRepository;
import com.chebh.billing.shared.exception.ErrorCode;
import com.chebh.billing.shared.exception.ResourceNotFoundException;

@Service
public class InvoiceFinalizationService {

	private final InvoiceRepository invoiceRepository;

	public InvoiceFinalizationService(InvoiceRepository invoiceRepository) {
		this.invoiceRepository = invoiceRepository;
	}

	@Transactional
	public Invoice finalizeInvoice(UUID invoiceId) {
		Invoice invoice = requireInvoice(invoiceId);
		invoice.finalizeInvoice(OffsetDateTime.now(ZoneOffset.UTC));
		return invoice;
	}

	@Transactional
	public Invoice voidInvoice(UUID invoiceId) {
		Invoice invoice = requireInvoice(invoiceId);
		invoice.markVoid(OffsetDateTime.now(ZoneOffset.UTC));
		return invoice;
	}

	private Invoice requireInvoice(UUID invoiceId) {
		return invoiceRepository.findById(invoiceId)
				.orElseThrow(() -> new ResourceNotFoundException(ErrorCode.INVOICE_NOT_FOUND, "Invoice not found"));
	}
}
