package com.chebh.billing.invoice.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.chebh.billing.invoice.domain.Invoice;
import com.chebh.billing.invoice.service.InvoiceFinalizationService;
import com.chebh.billing.invoice.service.InvoiceService;
import com.chebh.billing.invoice.web.dto.InvoiceLineResponse;
import com.chebh.billing.invoice.web.dto.InvoiceResponse;
import com.chebh.billing.payment.service.PaymentService;
import com.chebh.billing.payment.web.dto.PaymentAttemptResponse;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;

@RestController
@RequestMapping("/api/v1/invoices")
public class InvoiceController {

	private final InvoiceService invoiceService;
	private final InvoiceFinalizationService finalizationService;
	private final PaymentService paymentService;

	public InvoiceController(InvoiceService invoiceService, InvoiceFinalizationService finalizationService,
			PaymentService paymentService) {
		this.invoiceService = invoiceService;
		this.finalizationService = finalizationService;
		this.paymentService = paymentService;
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

	@PostMapping("/{id}/write-off")
	public InvoiceResponse writeOff(@PathVariable UUID id,
			@Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER, required = true,
					description = "Required key for replay-safe invoice write-off")
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
		return invoiceService.writeOff(id, idempotencyKey);
	}

	@PostMapping("/{id}/retry-payment")
	@ResponseStatus(HttpStatus.CREATED)
	public PaymentAttemptResponse retryPayment(@PathVariable UUID id,
			@Parameter(name = "Idempotency-Key", in = ParameterIn.HEADER, required = true,
					description = "Required key for replay-safe payment retry")
			@RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey) {
		return paymentService.retryPayment(id, idempotencyKey);
	}

	private InvoiceResponse response(Invoice invoice) {
		List<InvoiceLineResponse> lines = invoiceService.getLines(invoice.getId()).stream()
				.map(InvoiceLineResponse::from)
				.toList();
		return InvoiceResponse.from(invoice, lines);
	}
}
