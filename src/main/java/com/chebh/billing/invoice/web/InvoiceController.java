package com.chebh.billing.invoice.web;

import java.util.List;
import java.util.UUID;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.service.InvoiceFinalizationService;
import com.chebh.billing.invoice.service.InvoiceService;
import com.chebh.billing.invoice.web.dto.InvoiceLineResponse;
import com.chebh.billing.invoice.web.dto.InvoiceResponse;

@RestController
@RequestMapping("/api/v1/invoices")
public class InvoiceController {

	private final InvoiceService invoiceService;
	private final InvoiceFinalizationService finalizationService;

	public InvoiceController(InvoiceService invoiceService, InvoiceFinalizationService finalizationService) {
		this.invoiceService = invoiceService;
		this.finalizationService = finalizationService;
	}

	@GetMapping("/{id}")
	public InvoiceResponse get(@PathVariable UUID id) {
		return response(invoiceService.get(id));
	}

	@GetMapping("/subscription/{subscriptionId}")
	public List<InvoiceResponse> listBySubscription(@PathVariable UUID subscriptionId) {
		return invoiceService.listForSubscription(subscriptionId).stream()
				.map(this::response)
				.toList();
	}

	@PatchMapping("/{id}/finalize")
	public InvoiceResponse finalizeInvoice(@PathVariable UUID id) {
		return response(finalizationService.finalizeInvoice(id));
	}

	@PatchMapping("/{id}/void")
	public InvoiceResponse voidInvoice(@PathVariable UUID id) {
		return response(finalizationService.voidInvoice(id));
	}

	private InvoiceResponse response(Invoice invoice) {
		List<InvoiceLineResponse> lines = invoiceService.getLines(invoice.getId()).stream()
				.map(InvoiceLineResponse::from)
				.toList();
		return InvoiceResponse.from(invoice, lines);
	}
}
